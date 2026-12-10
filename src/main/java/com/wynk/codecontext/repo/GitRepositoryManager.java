package com.wynk.codecontext.repo;

import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.security.OutboundUrlGuard;
import com.wynk.codecontext.security.PathContainment;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.HttpConfig;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class GitRepositoryManager {
    private static final Set<String> IGNORED = Set.of(".git", "target", "build", "node_modules", "vendor", "dist", "out", ".gradle");
    private final CodeContextProperties properties;
    private final ConcurrentHashMap<Path,Object> locks = new ConcurrentHashMap<>();
    private final OutboundUrlGuard.NameResolver nameResolver;
    private GitHubAppIntegration githubApp;
    @Autowired(required=false) public void githubApp(GitHubAppIntegration app){this.githubApp=app;}
    @Autowired
    public GitRepositoryManager(CodeContextProperties properties) { this(properties, InetAddressResolver.INSTANCE); }
    /** Test seam for injecting a fake DNS resolver; not a Spring injection point. */
    GitRepositoryManager(CodeContextProperties properties, OutboundUrlGuard.NameResolver nameResolver) {
        this.properties = properties;
        this.nameResolver = nameResolver;
    }

    public void validateRegistrationUrl(String url) {
        try {validateUrl(url);}catch(IOException failure){throw new IllegalArgumentException("repository URL is not accessible",failure);}
    }
    public static void requireProviderIdentity(String url,String owner,String name) {
        var uri=java.net.URI.create(url);
        if("https".equalsIgnoreCase(uri.getScheme())&&(uri.getPath()==null||!uri.getPath().replaceFirst("\\.git$","").equalsIgnoreCase("/"+owner+"/"+name)))
            throw new IllegalArgumentException("registered repository identity must match its Git provider URL");
    }

    /** Read-only ref advertisement verifies access and discovers symbolic HEAD without build execution. */
    public String verifyAccessAndBranch(String url,String requested) {
        validateRegistrationUrl(url);
        if(requested!=null&&!requested.isBlank()&&!org.eclipse.jgit.lib.Repository.isValidRefName("refs/heads/"+requested))
            throw new IllegalArgumentException("invalid repository branch");
        Path temporary=null;
        try {
            temporary=Files.createTempDirectory("code-context-discovery-");
            try(Git probe=Git.init().setDirectory(temporary.toFile()).call()) {
                disableHttpRedirects(probe);
                var configuration=probe.getRepository().getConfig();
                configuration.setString("remote","origin","url",url);configuration.save();
                var command=probe.lsRemote().setRemote("origin").setTimeout(properties.gitTimeoutSeconds());
                String credential=credential(url);
                if(!credential.isBlank())command.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token",credential));
                var refs=command.call();
                String branch=requested;
                if(branch==null||branch.isBlank())branch=refs.stream().filter(r->r.getName().equals("HEAD")&&r.isSymbolic())
                        .map(r->r.getTarget().getName()).filter(n->n.startsWith("refs/heads/"))
                        .map(n->n.substring("refs/heads/".length())).findFirst()
                        .orElseThrow(()->new IllegalArgumentException("remote has no discoverable default branch"));
                String selected="refs/heads/"+branch;
                if(refs.stream().noneMatch(r->r.getName().equals(selected)))throw new IllegalArgumentException("requested remote branch does not exist");
                return branch;
            }
        }catch(Exception failure){throw new IllegalArgumentException("repository access or branch verification failed",failure);}
        finally {
            if(temporary!=null)try(var paths=Files.walk(temporary)) {
                for(Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }catch(IOException failure){throw new IllegalStateException("could not remove repository discovery temporary files",failure);}
        }
    }

    public Path sync(RepositoryRecord repo) throws Exception {
        return synchronize(repo,null,null).root();
    }

    public record RefSync(Path root, String commit) {}

    public static boolean isSnapshotRef(String ref) {
        return ref!=null && ref.length()<=255 && (ref.startsWith("refs/heads/")||ref.startsWith("refs/tags/"))
                && org.eclipse.jgit.lib.Repository.isValidRefName(ref);
    }

    public RefSync syncRef(RepositoryRecord repo,String ref) throws Exception {
        if(!isSnapshotRef(ref))throw new IllegalArgumentException("full branch or tag ref required");
        return synchronize(repo,ref,null);
    }

    public Path syncPullRequest(RepositoryRecord repo,long number) throws Exception {
        if(number<1)throw new IllegalArgumentException("invalid pull request number");
        return synchronize(repo,null,"refs/pull/"+number+"/head").root();
    }

    private RefSync synchronize(RepositoryRecord repo,String requestedRef,String pullRef) throws Exception {
        Path root = safeRoot().resolve(safeComponent(repo.owner())).resolve(safeComponent(repo.name())).normalize();
        if (!root.startsWith(safeRoot())) throw new IOException("repository path escaped configured root");
        PathContainment.rejectSymlinkAncestors(safeRoot(), root);
        validateUrl(repo.cloneUrl());
        synchronized (locks.computeIfAbsent(root, k -> new Object())) {
            if (!Files.exists(root.resolve(".git"))) {
                validateUrl(repo.cloneUrl()); Files.createDirectories(root.getParent());
                PathContainment.rejectSymlinkAncestors(safeRoot(), root);
                // Init + fetch (instead of cloneRepository) so http.followRedirects=false is set
                // before the first HTTPS request and redirect-based SSRF cannot land on private IPs.
                try (Git git = Git.init().setDirectory(root.toFile()).setInitialBranch(repo.defaultBranch()).call()) {
                    disableHttpRedirects(git);
                    var config = git.getRepository().getConfig();
                    config.setString("remote", "origin", "url", repo.cloneUrl());
                    config.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
                    config.save();
                    var fetch = git.fetch().setRemote("origin").setRemoveDeletedRefs(true).setTimeout(properties.gitTimeoutSeconds());
                    String credential=credential(repo.cloneUrl());
                    if (!credential.isBlank()) {
                        fetch.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token", credential));
                    }
                    fetch.call();
                    String remoteBranch = "origin/" + repo.defaultBranch();
                    if (git.getRepository().resolve(remoteBranch) == null) {
                        throw new IOException("remote branch missing after fetch: " + repo.defaultBranch());
                    }
                    git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(remoteBranch).call();
                }
            }
            try (Git git = Git.open(root.toFile())) {
                PathContainment.rejectSymlinkAncestors(safeRoot(), root);
                disableHttpRedirects(git);
                String[] origins=git.getRepository().getConfig().getStringList("remote","origin","url");
                if(origins.length!=1||!repo.cloneUrl().equals(origins[0]))
                    throw new IOException("mirror origin does not match registered repository");
                validateUrl(origins[0]);
                String credential=credential(repo.cloneUrl());
                var fetch=git.fetch().setRemote("origin").setRemoveDeletedRefs(true).setTimeout(properties.gitTimeoutSeconds());
                if(requestedRef!=null&&requestedRef.startsWith("refs/tags/")) {
                    fetch.setRefSpecs(new org.eclipse.jgit.transport.RefSpec("+refs/heads/*:refs/remotes/origin/*"),
                            new org.eclipse.jgit.transport.RefSpec("+refs/tags/*:refs/code-context/tags/*"));
                }
                if(pullRef!=null) {
                    // Fetch advertised PR heads from the registered origin. A wildcard also supports
                    // providers that stop advertising a head after a close.
                    fetch.setRefSpecs(new org.eclipse.jgit.transport.RefSpec("+refs/heads/*:refs/remotes/origin/*"),
                            new org.eclipse.jgit.transport.RefSpec("+"+pullRef+":refs/code-context/"+pullRef));
                }
                if(!credential.isBlank())fetch.setCredentialsProvider(new UsernamePasswordCredentialsProvider("x-access-token",credential));
                var fetched=fetch.call();
                if(requestedRef!=null) {
                    var advertised=fetched.getAdvertisedRef(requestedRef);
                    if(advertised==null)return new RefSync(root,null);
                    try(var walk=new RevWalk(git.getRepository())) {
                        return new RefSync(root,walk.parseCommit(advertised.getObjectId()).name());
                    }
                }
                var upstream = git.getRepository().exactRef("refs/remotes/origin/" + repo.defaultBranch());
                if (upstream == null) throw new IOException("remote default branch is unavailable");
                git.checkout().setName(repo.defaultBranch()).call();
                git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(upstream.getObjectId().name()).call();
            }
        }
        return new RefSync(root,null);
    }

    public String head(Path root) throws IOException {
        try (Git git = Git.open(root.toFile())) { return git.getRepository().resolve("HEAD").name(); }
    }
    public String requireCommit(Path root, String sha) throws IOException {
        if (!ObjectId.isId(sha)) throw new IllegalArgumentException("an exact Git commit is required");
        try (Git git = Git.open(root.toFile()); var walk = new org.eclipse.jgit.revwalk.RevWalk(git.getRepository())) {
            ObjectId id = ObjectId.fromString(sha);
            var commit = walk.parseCommit(id);
            if (!commit.equals(id)) throw new IOException("requested object is not a commit");
            return commit.name();
        } catch (org.eclipse.jgit.errors.MissingObjectException | org.eclipse.jgit.errors.IncorrectObjectTypeException unavailable) {
            throw new IOException("requested commit is unavailable in the repository");
        }
    }

    public List<String> mergeBases(Path root, String base, String head) throws IOException {
        if (!ObjectId.isId(base) || !ObjectId.isId(head)) throw new IllegalArgumentException("exact Git commits are required");
        var result = com.wynk.codecontext.port.git.ProcessRunner.runResult(
                List.of("git", "merge-base", "--all", base, head), root, 3,
                java.util.Map.of("GIT_CONFIG_NOSYSTEM", "1", "GIT_CONFIG_GLOBAL", "/dev/null", "GIT_NO_REPLACE_OBJECTS", "1"));
        if (result.exitCode() == 1 && result.output().isEmpty()) return List.of();
        var commits = result.output().lines().sorted().toList();
        if (result.exitCode() != 0 || commits.isEmpty() || commits.stream().anyMatch(commit -> !ObjectId.isId(commit))) {
            throw new IOException("Git merge-base evidence is unavailable");
        }
        return commits;
    }

    public List<HistoryEntry> firstParentHistory(Path root, String sha, int maxEntries) throws IOException {
        if (!ObjectId.isId(sha) || maxEntries < 1 || maxEntries > 101) {
            throw new IllegalArgumentException("invalid history bounds");
        }
        try (Git git = Git.open(root.toFile()); var walk = new RevWalk(git.getRepository())) {
            var entries = new ArrayList<HistoryEntry>();
            var commit = walk.parseCommit(ObjectId.fromString(sha));
            while (true) {
                var author = commit.getAuthorIdent();
                var subject = commit.getShortMessage();
                entries.add(new HistoryEntry(commit.name(), java.time.Instant.ofEpochSecond(commit.getCommitTime()),
                        author == null ? "" : bounded(author.getName(), 256), bounded(subject, 512)));
                if (entries.size() == maxEntries || commit.getParentCount() == 0) return List.copyOf(entries);
                commit = walk.parseCommit(commit.getParent(0));
            }
        }
    }

    public List<BlameEntry> blame(Path root,String commit,String path,int start,int end) throws Exception {
        if(!ObjectId.isId(commit)||start<1||end<start||end-start>=100||path.indexOf('\n')>=0||path.indexOf('\r')>=0)
            throw new IllegalArgumentException("invalid blame range or path");
        readFileAtRevision(root,commit,path,1_048_576);
        String output=com.wynk.codecontext.port.git.ProcessRunner.run(
                List.of("git","blame","--no-textconv","--line-porcelain","-L",start+","+end,commit,"--",path),
                root,3,java.util.Map.of("GIT_CONFIG_NOSYSTEM","1","GIT_CONFIG_GLOBAL","/dev/null","GIT_NO_REPLACE_OBJECTS","1"));
        var header=java.util.regex.Pattern.compile("^([a-f0-9]{40}) ([0-9]+) ([0-9]+)(?: [0-9]+)?$");
        var entries=new ArrayList<BlameEntry>();
        String sha=null,author="",subject="";
        int original=0,line=0;
        for(var field:output.lines().toList()) {
            var match=header.matcher(field);
            if(match.matches()) {
                sha=match.group(1);original=Integer.parseInt(match.group(2));line=Integer.parseInt(match.group(3));
                author="";subject="";
            } else if(field.startsWith("author "))author=bounded(field.substring(7),256);
            else if(field.startsWith("summary "))subject=bounded(field.substring(8),512);
            else if(field.startsWith("filename ")&&sha!=null)entries.add(new BlameEntry(line,original,sha,author,subject));
        }
        return List.copyOf(entries);
    }

    public CodeOwnersEvidence codeOwners(Path root,String commit,String path) throws IOException {
        try(Git git=Git.open(root.toFile());var walk=new RevWalk(git.getRepository())) {
            var tree=walk.parseCommit(ObjectId.fromString(commit)).getTree();
            for(String candidate:List.of(".github/CODEOWNERS","CODEOWNERS","docs/CODEOWNERS")) {
                try(var match=TreeWalk.forPath(git.getRepository(),candidate,tree)) {
                    if(match==null)continue;
                    if(match.getFileMode(0)!=org.eclipse.jgit.lib.FileMode.REGULAR_FILE
                            &&match.getFileMode(0)!=org.eclipse.jgit.lib.FileMode.EXECUTABLE_FILE)
                        return new CodeOwnersEvidence("UNSUPPORTED_CODEOWNERS_FILE",candidate,null,null,List.of(),0);
                    var loader=git.getRepository().open(match.getObjectId(0));
                    if(loader.getSize()>1_048_576)
                        return new CodeOwnersEvidence("CODEOWNERS_FILE_TOO_LARGE",candidate,null,null,List.of(),0);
                    String rules=new String(loader.getBytes(1_048_576),java.nio.charset.StandardCharsets.UTF_8);
                    return applyOwnershipRules(candidate,path,rules);
                }
            }
        }
        return new CodeOwnersEvidence("CODEOWNERS_NOT_PRESENT",null,null,null,List.of(),0);
    }

    /** Package-visible for deterministic CODEOWNERS precedence tests. Last matching supported rule wins. */
    static CodeOwnersEvidence applyOwnershipRules(String source,String path,String rules) {
        String pattern=null;
        Integer line=null;
        List<String> owners=List.of();
        int unsupported=0;
        var entries=rules.lines().toList();
        for(int i=0;i<entries.size();i++) {
            var rule=entries.get(i).strip();
            if(rule.isBlank()||rule.startsWith("#"))continue;
            // GitHub section headers are not ownership rules; skip without unsupported penalty.
            if(rule.startsWith("[")&&rule.endsWith("]")&&!rule.contains(" "))continue;
            String[] tokens=rule.split("\\s+");
            String candidate=tokens[0];
            if(candidate.startsWith("!")||candidate.contains("[")||candidate.contains("]")||candidate.contains("\\")) {
                unsupported++;
                continue;
            }
            var parsed=new org.eclipse.jgit.ignore.FastIgnoreRule(candidate);
            if(parsed.isEmpty()||!parsed.isMatch(path,false))continue;
            pattern=candidate;
            line=i+1;
            owners=Arrays.stream(tokens).skip(1).takeWhile(value->!value.startsWith("#")).toList();
        }
        return new CodeOwnersEvidence(line==null?"NO_MATCHING_RULE":"DECLARED_CODE_OWNERS",source,line,pattern,owners,unsupported);
    }

    public record CodeOwnersEvidence(String status,String source,Integer line,String pattern,List<String> owners,int unsupportedRules) {}

    public record BlameEntry(int line,int originalLine,String commit,String author,String subject) {}

    private static String bounded(String value, int maximum) {
        return value.length() <= maximum ? value : value.substring(0, value.offsetByCodePoints(0,
                Math.min(maximum, value.codePointCount(0, value.length()))));
    }

    public record HistoryEntry(String commit, java.time.Instant committedAt, String author, String subject) {}

    private String credential(String url) {
        if("file".equalsIgnoreCase(java.net.URI.create(url).getScheme()))return "";
        return githubApp!=null&&githubApp.enabled()?githubApp.contentToken(url):properties.gitAccessToken();
    }

    /** Removes a repository mirror under the configured root; refuses symlink escapes. */
    public void deleteMirrorIfOriginMatches(RepositoryRecord repo)throws IOException {
        Path root=safeRoot();Path mirror=root.resolve(safeComponent(repo.owner())).resolve(safeComponent(repo.name())).normalize();
        PathContainment.rejectSymlinkAncestors(root,mirror.resolve(".git/config"));
        if(Files.exists(mirror.resolve(".git")))try(Git checkout=Git.open(mirror.toFile())) {
            if(!repo.cloneUrl().equals(checkout.getRepository().getConfig().getString("remote","origin","url")))
                throw new IOException("old mirror origin changed");
        }
        deleteMirror(repo);
    }
    public void deleteMirror(RepositoryRecord repo) throws IOException {
        Path root = safeRoot();
        Path mirror = root.resolve(safeComponent(repo.owner())).resolve(safeComponent(repo.name())).normalize();
        PathContainment.requireUnder(root, mirror);
        PathContainment.rejectSymlinkAncestors(root, mirror);
        if (!Files.exists(mirror, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isSymbolicLink(mirror)) throw new IOException("symlinked repository path rejected");
        try (var walk = PathContainment.walkContained(mirror)) {
            List<Path> paths = walk.sorted(java.util.Comparator.reverseOrder()).toList();
            for (Path path : paths) {
                if (PathContainment.isSymlink(path)) throw new IOException("symlinked repository path rejected");
                Files.deleteIfExists(path);
            }
        }
        locks.remove(mirror);
    }

    public List<SourceFile> filesAt(Path root, String revision) throws Exception {
        List<SourceFile> files = new ArrayList<>();
        try (Git git = Git.open(root.toFile()); RevWalk walk = new RevWalk(git.getRepository())) {
            ObjectId id = git.getRepository().resolve(revision + "^{tree}");
            if (id == null) throw new IOException("unknown Git tree");
            try (TreeWalk tree = new TreeWalk(git.getRepository())) {
                tree.addTree(walk.parseTree(id)); tree.setRecursive(true);
                while (tree.next()) {
                    String path = tree.getPathString();
                    if (skip(path) || tree.getFileMode(0).getObjectType() != org.eclipse.jgit.lib.Constants.OBJ_BLOB) continue;
                    long size = tree.getObjectReader().open(tree.getObjectId(0)).getSize();
                    if (size <= 0 || size > properties.maxFileBytes()) continue;
                    byte[] bytes = tree.getObjectReader().open(tree.getObjectId(0)).getBytes((int)properties.maxFileBytes());
                    String content = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
                    if (content.indexOf('\0') >= 0) continue;
                    files.add(new SourceFile(path, content, tree.getObjectId(0).name()));
                }
            }
        }
        return List.copyOf(files);
    }
    public String readFileAtRevision(Path root,String revision,String relativePath,long maxBytes) throws Exception {
        Path normalized=Path.of(relativePath).normalize();
        if(normalized.isAbsolute()||normalized.startsWith("..")||relativePath.indexOf('\0')>=0)throw new IllegalArgumentException("unsafe source path");
        String repoPath=normalized.toString().replace('\\','/');
        try(Git git=Git.open(root.toFile());RevWalk walk=new RevWalk(git.getRepository())) {
            ObjectId commit=git.getRepository().resolve(revision+"^{tree}");if(commit==null)throw new IOException("indexed commit is unavailable");
            try(TreeWalk tree=TreeWalk.forPath(git.getRepository(),repoPath,walk.parseTree(commit))) {
                if(tree==null||tree.getFileMode(0).getObjectType()!=org.eclipse.jgit.lib.Constants.OBJ_BLOB||tree.getFileMode(0).getObjectType()==org.eclipse.jgit.lib.Constants.OBJ_COMMIT)throw new java.nio.file.NoSuchFileException(relativePath,null,"file not found in indexed commit");
                var loader=git.getRepository().open(tree.getObjectId(0));if(loader.getSize()>maxBytes)throw new IOException("file exceeds read limit");
                byte[] content=loader.getBytes((int)maxBytes);if(new String(content,java.nio.charset.StandardCharsets.UTF_8).indexOf('\0')>=0)throw new IOException("binary source file cannot be displayed");
                return new String(content,java.nio.charset.StandardCharsets.UTF_8);
            }
        }
    }
    private Path safeRoot() throws IOException { Path p=Path.of(properties.repositoryRoot()).toAbsolutePath().normalize(); Files.createDirectories(p); return p.toRealPath(); }
    private static String safeComponent(String s) { if (s==null || !s.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}") || s.equals("..")) throw new IllegalArgumentException("invalid repository identity"); return s; }
    private static boolean skip(String path) { for(String part:path.split("/")) if(IGNORED.contains(part)) return true; String l=path.toLowerCase(Locale.ROOT); return l.endsWith(".jar")||l.endsWith(".class")||l.endsWith(".lock")||l.endsWith(".min.js")||l.endsWith(".png")||l.endsWith(".jpg")||l.endsWith(".pdf"); }
    private void validateUrl(String value) throws IOException {
        try {
            var uri=java.net.URI.create(value);
            if("file".equalsIgnoreCase(uri.getScheme())) {
                Path allowed=Path.of(properties.localGitRoot()).toAbsolutePath().normalize().toRealPath();
                Path local=Path.of(uri).toRealPath(); if(!local.startsWith(allowed)||!Files.isDirectory(local.resolve(".git")))throw new IllegalArgumentException("local repository must be inside LOCAL_GIT_ROOT"); return;
            }
            var allowedHosts=Arrays.stream(properties.gitAllowedHosts().split(",")).map(String::strip).filter(h->!h.isBlank()).collect(Collectors.toUnmodifiableSet());
            OutboundUrlGuard.requireAllowlistedHttps(value, allowedHosts, nameResolver);
            if (!uri.getPath().matches("/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+(?:\\.git)?")) {
                throw new IllegalArgumentException("clone URL host/scheme/path is not allowed");
            }
        } catch (IllegalArgumentException ex) { throw ex; }
        catch (RuntimeException ex) { throw new IllegalArgumentException("invalid or disallowed clone URL",ex); }
    }
    private static void disableHttpRedirects(Git git) throws IOException {
        var config = git.getRepository().getConfig();
        config.setEnum(HttpConfig.HTTP, null, HttpConfig.FOLLOW_REDIRECTS_KEY, HttpConfig.HttpRedirectMode.FALSE);
        config.setInt(HttpConfig.HTTP, null, HttpConfig.MAX_REDIRECTS_KEY, 0);
        config.save();
    }
    public record SourceFile(String path, String content, String blobSha) {}

    /** Default DNS resolver; package-visible for adversarial tests. */
    enum InetAddressResolver implements OutboundUrlGuard.NameResolver {
        INSTANCE;
        @Override public java.net.InetAddress[] resolve(String host) throws java.net.UnknownHostException {
            return java.net.InetAddress.getAllByName(host);
        }
    }
}
