package com.wynk.codecontext.mcp;

import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.repo.GitRepositoryManager;
import com.wynk.codecontext.repo.RepositoryStore;
import com.wynk.codecontext.search.ZoektSearchService;
import com.wynk.codecontext.port.contract.PostgresContractIndexStore;
import com.wynk.codecontext.port.contract.PostgresContractIndexStore.StoredIndex;
import com.wynk.codecontext.port.contract.compat.ContractCompatibilityEngine;
import com.wynk.codecontext.port.contract.compat.CompatibilityModels.ContractChange;
import com.wynk.codecontext.port.contract.graph.CrossRepoImpactResolver;
import com.wynk.codecontext.port.contract.graph.CrossRepoImpactResolver.AnalysisStatus;
import com.wynk.codecontext.port.contract.graph.MavenConsumerBridge;
import com.wynk.codecontext.port.contract.source.JavaCallSiteAnalyzer;
import com.wynk.codecontext.index.ConsumerContractIndexRefresher;
import com.wynk.codecontext.ops.PlatformMetrics;
import com.wynk.codecontext.query.ApplicableRulesResolver;
import com.wynk.codecontext.query.ApprovedMetadataPolicy;
import com.wynk.codecontext.query.GraphQueries;
import com.wynk.codecontext.query.MixedGraphTraversal;
import com.wynk.codecontext.query.RuleCatalogueStore;
import com.wynk.codecontext.query.SearchQueries;
import com.wynk.codecontext.query.SymbolQueries;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CodeContextTools {
    private final ZoektSearchService search; private final RepositoryStore repos; private final JdbcTemplate jdbc; private final EmbeddingModel embeddings; private final GitRepositoryManager git; private final CodeContextProperties props;
    private final PostgresContractIndexStore contractIndexes; private final ContractCompatibilityEngine compatibility; private final CrossRepoImpactResolver impactResolver; private final JsonMapper objectMapper; private final ConsumerContractIndexRefresher contractRefresher;
    private final SymbolQueries symbols; private final GraphQueries graph; private final SearchQueries searches;
    private final MixedGraphTraversal mixedGraph;
    private final ApplicableRulesResolver applicableRules;
    private final ApprovedMetadataPolicy metadataPolicy;
    private final RuleCatalogueStore ruleCatalogue;
    @org.springframework.beans.factory.annotation.Value("${code-context.oasdiff-executable:}")
    private String oasdiffExecutable;
    @org.springframework.beans.factory.annotation.Value("${code-context.oasdiff-sha256:}")
    private String oasdiffSha256;
    @org.springframework.beans.factory.annotation.Value("${code-context.schema-registry-url:}")
    private String schemaRegistryUrl;
    @org.springframework.beans.factory.annotation.Value("${code-context.schema-registry-hosts:}")
    private String schemaRegistryHosts;
    @org.springframework.beans.factory.annotation.Value("${code-context.schema-registry-bindings:}")
    private String schemaRegistryBindings;
    @org.springframework.beans.factory.annotation.Value("${code-context.schema-registry-authorization:}")
    private String schemaRegistryAuthorization;
    private final PlatformMetrics metrics;
    public CodeContextTools(ZoektSearchService s,RepositoryStore r,JdbcTemplate j,@org.jspecify.annotations.Nullable EmbeddingModel e,GitRepositoryManager g,CodeContextProperties p,PostgresContractIndexStore contractIndexes,ContractCompatibilityEngine compatibility,CrossRepoImpactResolver impactResolver,JsonMapper objectMapper,ConsumerContractIndexRefresher contractRefresher){
        this(s,r,j,e,g,p,contractIndexes,compatibility,impactResolver,objectMapper,contractRefresher,new PlatformMetrics(new SimpleMeterRegistry()));
    }
    public CodeContextTools(ZoektSearchService s,RepositoryStore r,JdbcTemplate j,@org.jspecify.annotations.Nullable EmbeddingModel e,GitRepositoryManager g,CodeContextProperties p,PostgresContractIndexStore contractIndexes,ContractCompatibilityEngine compatibility,CrossRepoImpactResolver impactResolver,JsonMapper objectMapper,ConsumerContractIndexRefresher contractRefresher,PlatformMetrics metrics){
        this(s,r,j,e,g,p,contractIndexes,compatibility,impactResolver,objectMapper,contractRefresher,metrics,
                j==null?null:new SymbolQueries(j),j==null?null:new GraphQueries(j),
                j==null||e==null||p==null||objectMapper==null?null:new SearchQueries(s,r,j,e,p,objectMapper),
                new ApprovedMetadataPolicy());
    }
    @Autowired
    public CodeContextTools(ZoektSearchService s,RepositoryStore r,JdbcTemplate j,@org.jspecify.annotations.Nullable EmbeddingModel e,GitRepositoryManager g,CodeContextProperties p,PostgresContractIndexStore contractIndexes,ContractCompatibilityEngine compatibility,CrossRepoImpactResolver impactResolver,JsonMapper objectMapper,ConsumerContractIndexRefresher contractRefresher,PlatformMetrics metrics,SymbolQueries symbols,GraphQueries graph,SearchQueries searches,
            @org.springframework.beans.factory.annotation.Autowired(required=false) ApprovedMetadataPolicy metadataPolicy){
        search=s;repos=r;jdbc=j;embeddings=e;git=g;props=p;this.contractIndexes=contractIndexes;this.compatibility=compatibility;this.impactResolver=impactResolver;this.objectMapper=objectMapper;this.contractRefresher=contractRefresher;this.metrics=metrics;this.symbols=symbols;this.graph=graph;this.searches=searches;
        this.mixedGraph=j==null?null:new MixedGraphTraversal(j);
        this.applicableRules=g==null?null:new ApplicableRulesResolver(g);
        this.metadataPolicy=metadataPolicy==null?new ApprovedMetadataPolicy():metadataPolicy;
        this.ruleCatalogue=j==null?null:new RuleCatalogueStore(j);
    }
    private String team(){return String.valueOf(SecurityContextHolder.getContext().getAuthentication().getPrincipal());}
    private RepositoryRecord allowed(String key){String[] p=key.split("/",2);if(p.length!=2)throw new IllegalArgumentException("repository must be owner/name");return repos.find(p[0],p[1]).filter(r->repos.findAccessible(team()).stream().anyMatch(x->x.id().equals(r.id()))).orElseThrow(()->new SecurityException("repository not found or access denied"));}

    @Tool(description="Search exact text or regular expressions across repositories the authenticated team may access.")
    public String search_code(String query){
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
            String json=normalizeSearchResponse(searches.searchAllAccessible(query));
            outcome=coverageOf(json);
            return json;
        } catch(RuntimeException e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"search_code",outcome); }
    }

    @Tool(description="Search one or more repositories at the text-ready default branch or an exact indexed commit using Zoekt query syntax.")
    public String search(String query,
            @ToolParam(required=false,description="Single repository owner/name; omit with repositories for multi-repo scope") String repository,
            @ToolParam(required=false,description="Exact Git commit SHA or full branch or tag ref") String commit,
            @ToolParam(required=false,description="Optional authorized repository keys for multi-repo search") List<String> repositories) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
            String json;
            if(repositories!=null&&!repositories.isEmpty()) {
                if(repository!=null&&!repository.isBlank())throw new IllegalArgumentException("select repository or repositories");
                json=normalizeSearchResponse(searches.searchRepositories(team(),query,repositories,commit));
            } else if(repository==null||repository.isBlank()) {
                json=normalizeSearchResponse(searches.searchAllAccessible(query));
            } else {
                json=normalizeSearchResponse(searches.searchRepository(query,repository,commit));
            }
            outcome=coverageOf(json);
            return json;
        } catch(Exception e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"search",outcome); }
    }

    private String normalizeSearchResponse(String json) {
        var root=(tools.jackson.databind.node.ObjectNode)objectMapper.readTree(json);
        String status=root.path("status").asText("UNKNOWN");
        if(!root.has("coverage"))root.put("coverage",status);
        if(!root.has("provenance"))root.put("provenance","ZOEKT");
        if(!root.has("truncated"))root.put("truncated",false);
        return objectMapper.writeValueAsString(root);
    }

    @Tool(description="Read a UTF-8 source file from a Git repository, optionally limited to a one-based line range.")
    public String read_file(String repository,String path,
            @ToolParam(required=false,description="Optional first source line, defaults to 1") Integer startLine,
            @ToolParam(required=false,description="Optional last source line, defaults to the file end within the response bound") Integer endLine) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
            String json=readPayload(repository,path,null,startLine,endLine);
            outcome=coverageOf(json);
            return json;
        } catch(Exception e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"read_file",outcome); }
    }

    @Tool(description="Read UTF-8 source at the default branch's published revision or an exact indexed commit.")
    public String read(String repository,String path,
            @ToolParam(required=false,description="Exact Git commit SHA or full branch or tag ref") String commit,
            @ToolParam(required=false,description="First source line, inclusive") Integer startLine,
            @ToolParam(required=false,description="Last source line, inclusive") Integer endLine) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
            String json=readPayload(repository,path,commit,startLine,endLine);
            outcome=coverageOf(json);
            return json;
        } catch(Exception e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"read",outcome); }
    }

    private String readPayload(String repository,String path,String commit,Integer startLine,Integer endLine) throws Exception {
        RepositoryRecord repo=allowed(repository);
        if(path==null||path.isBlank()||Path.of(path).isAbsolute())throw new IllegalArgumentException("relative source path required");
        var revision=repos.resolveGeneration(team(),repo.id(),commit,RepositoryStore.Capability.TEXT).orElse(null);
        if(revision==null)return objectMapper.writeValueAsString(ToolResponses.unavailable(repo.key(),"NOT_INDEXED"));
        String resolved=revision.commit();
        String content=git.readFileAtRevision(Path.of(repo.mirrorPath()),resolved,path,1_048_576);
        List<String> lines=content.lines().toList();
        final int defaultWindow=80;
        boolean boundedDefault=startLine==null&&endLine==null;
        int start=startLine==null?1:Math.max(1,startLine);
        int end=endLine==null?(boundedDefault?Math.min(lines.size(),defaultWindow):lines.size()):Math.min(lines.size(),endLine);
        if(start>end||end-start>2000)throw new IllegalArgumentException("invalid line range");
        StringBuilder out=new StringBuilder();for(int i=start;i<=end;i++)out.append(i).append(": ").append(lines.get(i-1)).append('\n');
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repo.key());
        result.put("commit",resolved);
        result.put("generation",revision.generation().toString());
        result.put("path",path);
        result.put("startLine",start);
        result.put("endLine",end);
        result.put("content",out.toString());
        result.put("truncated",boundedDefault&&lines.size()>defaultWindow);
        result.put("coverage","TEXT_READY");
        result.put("provenance","GIT_MIRROR");
        return objectMapper.writeValueAsString(ToolResponses.mergeEnvelope(result,repo.key(),revision,
                "TEXT_READY","GIT_MIRROR",boundedDefault&&lines.size()>defaultWindow,List.of()));
    }

    @Tool(description="Find class, method, or symbol definitions with repository and exact line locations.")
    public String find_symbol(String symbol,String repository){
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
        var rows=ToolDeadline.withStatementTimeout(jdbc,Duration.ofMillis(250),
                () -> symbols.symbolRows(team(),symbol,repository,null));
        outcome=rows.isEmpty()?"NO_MATCHES":"COMPLETE";
        return objectMapper.writeValueAsString(ToolResponses.envelope(repository,null,
                rows.isEmpty()?"NO_MATCHES":"SYMBOLS_READY","PARSER",
                ToolResponses.truncated(rows,100),ToolResponses.page(rows,100)));
        } catch(RuntimeException e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"find_symbol",outcome); }
    }

    @Tool(description="Find definitions at the indexed default branch or a selected exact commit.")
    public String symbol(String symbol,String repository,
            @ToolParam(required=false,description="Exact Git commit SHA or full branch or tag ref") String commit,
            @ToolParam(required=false,description="Source path for enclosing-method lookup") String path,
            @ToolParam(required=false,description="1-based line for enclosing-method lookup") Integer line) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
        var repo=allowed(repository);
        var revision=repos.resolveGeneration(team(),repo.id(),commit,RepositoryStore.Capability.SYMBOLS).orElse(null);
        if(revision==null) {
            outcome="UNAVAILABLE";
            return objectMapper.writeValueAsString(ToolResponses.unavailable(repo.key(),"NOT_INDEXED"));
        }
        var queryResult=ToolDeadline.withStatementTimeout(jdbc,Duration.ofMillis(250),() -> java.util.Map.of(
                "rows",symbols.symbolRows(team(),symbol,repository,revision.generation()),
                "precise",symbols.scipEvidence(revision.generation(),symbol,true)));
        @SuppressWarnings("unchecked")
        var rows=(List<java.util.Map<String,Object>>)queryResult.get("rows");
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repository);
        result.put("commit",revision.commit());
        result.put("generation",revision.generation().toString());
        result.put("results",ToolResponses.page(rows,100));
        result.put("truncated",ToolResponses.truncated(rows,100));
        result.put("precise",queryResult.get("precise"));
        result.put("coverage",rows.isEmpty()?"NO_MATCHES":"SYMBOLS_READY");
        if(path!=null&&line!=null) {
            result.put("enclosing",ToolDeadline.withStatementTimeout(jdbc,Duration.ofMillis(250),
                    () -> symbols.enclosingAt(team(),revision.generation(),path,line)));
        }
        outcome=rows.isEmpty()?"NO_MATCHES":"COMPLETE";
        return objectMapper.writeValueAsString(ToolResponses.mergeEnvelope(result,repository,revision,
                rows.isEmpty()?"NO_MATCHES":"SYMBOLS_READY","SCIP_OR_PARSER",
                ToolResponses.truncated(rows,100),ToolResponses.page(rows,100)));
        } catch(Exception e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"symbol",outcome); }
    }

    @Tool(description="Return direct callers and callees of a symbol, including evidence and confidence.")
    public String get_neighbors(String repository,String symbol){
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
        RepositoryRecord repo=allowed(repository);
        var revision=repos.resolveGeneration(team(),repo.id(),null,RepositoryStore.Capability.SYMBOLS);
        if(revision.isEmpty()) {
            outcome="UNAVAILABLE";
            return objectMapper.writeValueAsString(ToolResponses.unavailable(repo.key(),"NOT_INDEXED"));
        }
        var rows=ToolDeadline.withStatementTimeout(jdbc,Duration.ofMillis(250),
                () -> graph.neighborRows(repo,revision.get().generation(),symbol));
        outcome=rows.isEmpty()?"NO_MATCHES":"COMPLETE";
        return objectMapper.writeValueAsString(ToolResponses.envelope(repo.key(),revision.get(),
                rows.isEmpty()?"NO_MATCHES":"SYMBOLS_READY","GRAPH",
                ToolResponses.truncated(rows,200),ToolResponses.page(rows,200)));
        } catch(RuntimeException e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"get_neighbors",outcome); }
    }

    @Tool(description="Return bounded mixed-graph neighbors (structural, semantic and contract edges) at the indexed default branch or an exact commit.")
    public String neighbors(String repository,String symbol,
            @ToolParam(required=false,description="Exact Git commit SHA or full branch or tag ref") String commit,
            @ToolParam(required=false,description="OUTBOUND, INBOUND or BOTH; defaults to OUTBOUND") String direction,
            @ToolParam(required=false,description="Traversal hops from 1 to 3; defaults to 1") Integer hops) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
        var repo=allowed(repository);
        var revision=repos.resolveGeneration(team(),repo.id(),commit,RepositoryStore.Capability.SYMBOLS).orElse(null);
        if(revision==null) {
            outcome="UNAVAILABLE";
            return objectMapper.writeValueAsString(ToolResponses.unavailable(repo.key(),"NOT_INDEXED"));
        }
        int hopLimit=hops==null?1:hops;
        var dir=MixedGraphTraversal.parseDirection(direction);
        var queryResult=ToolDeadline.withStatementTimeout(jdbc,Duration.ofMillis(250),() -> {
            var mixed=mixedGraph.traverse(team(),repo.id(),revision.generation(),revision.commit(),symbol,dir,hopLimit);
            return java.util.Map.of(
                    "rows",graph.neighborRows(repo,revision.generation(),symbol,dir),
                    "precise",symbols.scipEvidence(revision.generation(),symbol,false),
                    "mixed",mixedGraph.toPayload(mixed));
        });
        @SuppressWarnings("unchecked")
        var rows=(List<java.util.Map<String,Object>>)queryResult.get("rows");
        @SuppressWarnings("unchecked")
        var mixed=(java.util.Map<String,Object>)queryResult.get("mixed");
        var legacy=new java.util.LinkedHashMap<String,Object>();
        legacy.put("precise",queryResult.get("precise"));
        legacy.put("mixedGraph",mixed);
        legacy.put("direction",mixed.get("direction"));
        legacy.put("hops",mixed.get("hops"));
        legacy.put("completeness",mixed.get("completeness"));
        String status=rows.isEmpty()&&"NO_MATCHES".equals(String.valueOf(mixed.get("completeness")))
                ?"NO_MATCHES":Boolean.TRUE.equals(mixed.get("truncated"))?"PARTIAL":"SYMBOLS_READY";
        String provenance=Boolean.TRUE.equals(mixed.get("truncated"))
                ?"GRAPH_AND_SCIP_PARTIAL":"GRAPH_AND_SCIP";
        outcome=status.contains("NO_MATCH")?"NO_MATCHES":(provenance.contains("PARTIAL")?"PARTIAL":"COMPLETE");
        return objectMapper.writeValueAsString(ToolResponses.mergeEnvelope(legacy,repo.key(),revision,
                status,provenance,ToolResponses.truncated(rows,200)||Boolean.TRUE.equals(mixed.get("truncated")),
                ToolResponses.page(rows,200)));
        } catch(Exception e){ error=true; outcome="ERROR"; throw e; }
        finally { metrics.recordMcp(sample,error,"neighbors",outcome); }
    }

    public String semantic_search(String query,String repository,Integer limit) throws Exception {
        return semantic_search(query,repository,limit,null);
    }

    @Tool(description="Find code chunks by natural language using the self-hosted embedding model and pgvector cosine distance.")
    public String semantic_search(String query,String repository,Integer limit,
            @ToolParam(required=false,description="Exact Git commit SHA, requires repository") String commit) throws Exception {
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        try {
        RepositoryRecord scoped=repository==null||repository.isBlank()?null:allowed(repository);
        if(commit!=null&&scoped==null)throw new IllegalArgumentException("repository is required with an exact commit");
        if(query==null||query.isBlank()||query.length()>1024)
            throw new IllegalArgumentException("semantic search query must contain at most 1024 characters");
        if(embeddings==null) return objectMapper.writeValueAsString(
                ToolResponses.unavailable(scoped==null?null:scoped.key(),"EMBEDDINGS_DISABLED"));
        var revision=commit==null?null:repos.resolveGeneration(team(),scoped.id(),commit,RepositoryStore.Capability.EMBEDDINGS).orElse(null);
        if(commit!=null&&revision==null) {
            boolean indexed=repos.resolveGeneration(team(),scoped.id(),commit,RepositoryStore.Capability.TEXT).isPresent();
            return objectMapper.writeValueAsString(ToolResponses.unavailable(scoped.key(),
                    indexed?"EMBEDDINGS_UNAVAILABLE":"NOT_INDEXED"));
        }
        int n=limit==null?10:limit;
        List<java.util.Map<String,Object>> rows;
        rows=searches.semanticSearch(team(),query,scoped,revision,n);
        boolean truncated=rows.size()>n;
        var page=ToolResponses.page(rows,n);
        var legacy=new java.util.LinkedHashMap<String,Object>();
        legacy.put("status",page.isEmpty()?"NO_MATCHES":"COMPLETE");
        legacy.put("resolvedCommit",revision==null?java.util.Map.of("policy","PUBLISHED_DEFAULT"):java.util.Map.of("commit",revision.commit(),"generation",revision.generation().toString()));
        return objectMapper.writeValueAsString(ToolResponses.mergeEnvelope(legacy,
                scoped==null?null:scoped.key(),revision,page.isEmpty()?"NO_MATCHES":"EMBEDDINGS_READY",
                "PGVECTOR",truncated,page));
        } catch(RuntimeException e){ error=true; throw e; }
        finally { metrics.recordMcp(sample,error,"semantic_search",error?"ERROR":"COMPLETE"); }
    }


    @Tool(description="Return first-parent Git history or bounded file/symbol blame at an indexed revision.")
    public java.util.Map<String,Object> history(String repository,
            @ToolParam(required=false,description="Exact Git commit SHA or full branch or tag ref") String commit,
            @ToolParam(required=false,description="Number of entries between 1 and 100") Integer limit,
            @ToolParam(required=false,description="File path for blame evidence") String path,
            @ToolParam(required=false,description="Exact symbol identity to resolve to a file span before blame") String symbol,
            @ToolParam(required=false,description="First line to blame, defaults to 1") Integer startLine,
            @ToolParam(required=false,description="Last line to blame, defaults to the first line") Integer endLine) throws Exception {
        var repo=allowed(repository);
        var revision=repos.resolveGeneration(team(),repo.id(),commit,RepositoryStore.Capability.COMPLETE).orElse(null);
        if(revision==null)return ToolResponses.unavailable(repo.key(),"NOT_INDEXED");
        if(symbol!=null&&path!=null)throw new IllegalArgumentException("select symbol or path");
        if(symbol!=null) {
            var resolved=symbols.definitionAt(revision.generation(),symbol);
            if(resolved.isEmpty()) {
                var missing=new java.util.LinkedHashMap<String,Object>();
                missing.put("symbol",symbol);
                missing.put("evidenceType","SYMBOL_HISTORY");
                missing.put("status","SYMBOL_PATH_UNRESOLVED");
                missing.put("providerMetadata",metadataPolicy.projectPullRequestMetadata(null));
                return ToolResponses.mergeEnvelope(missing,repo.key(),revision,"INCOMPLETE","SYMBOL_HISTORY",false,List.of());
            }
            var location=resolved.get();
            path=location.path();
            startLine=location.startLine();
            endLine=location.endLine();
            int start=startLine;
            int end=Math.min(endLine,start+99);
            var entries=git.blame(Path.of(repo.mirrorPath()),revision.commit(),path,start,end);
            var legacy=new java.util.LinkedHashMap<String,Object>();
            legacy.put("symbol",location.symbol());
            legacy.put("path",path);
            legacy.put("startLine",start);
            legacy.put("endLine",end);
            legacy.put("symbolEvidence",location.evidenceSource());
            legacy.put("evidenceType","SYMBOL_HISTORY");
            legacy.put("ownership",git.codeOwners(Path.of(repo.mirrorPath()),revision.commit(),path));
            legacy.put("providerMetadata",metadataPolicy.projectPullRequestMetadata(null));
            return ToolResponses.mergeEnvelope(legacy,repo.key(),revision,"COMPLETE","SYMBOL_HISTORY",false,entries);
        }
        if(path!=null) {
            int start=startLine==null?1:startLine;
            var entries=git.blame(Path.of(repo.mirrorPath()),revision.commit(),path,start,endLine==null?start:endLine);
            var legacy=new java.util.LinkedHashMap<String,Object>();
            legacy.put("path",path);
            legacy.put("evidenceType","GIT_BLAME");
            legacy.put("ownership",git.codeOwners(Path.of(repo.mirrorPath()),revision.commit(),path));
            legacy.put("providerMetadata",metadataPolicy.projectPullRequestMetadata(null));
            return ToolResponses.mergeEnvelope(legacy,repo.key(),revision,"COMPLETE","GIT_BLAME",false,entries);
        }
        int maximum=limit==null?20:Math.max(1,Math.min(100,limit));
        var entries=git.firstParentHistory(Path.of(repo.mirrorPath()),revision.commit(),maximum+1);
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repo.key());
        result.put("commit",revision.commit());
        result.put("traversal","FIRST_PARENT");
        var page=ToolResponses.page(entries,maximum);
        result.put("results",page);
        result.put("truncated",ToolResponses.truncated(entries,maximum));
        result.put("providerMetadata",metadataPolicy.projectPullRequestMetadata(null));
        return ToolResponses.mergeEnvelope(result,repo.key(),revision,"COMPLETE","GIT_HISTORY",
                ToolResponses.truncated(entries,maximum),page);
    }

    private static boolean exactCommit(String value) {
        return value!=null&&org.eclipse.jgit.lib.ObjectId.isId(value);
    }

    @Tool(description="Compare contract compatibility between two exact indexed revisions. Results include extractor coverage and use the platform compatibility rules.")
    public java.util.Map<String,Object> contract_diff(String repository,String beforeCommit,String afterCommit,
            @ToolParam(required=false,description="Zero-based result offset") Integer offset,
            @ToolParam(required=false,description="OpenAPI YAML or JSON path to compare using oasdiff") String openApiPath,
            @ToolParam(required=false,description="Authorized Schema Registry subject for version evidence") String registrySubject,
            @ToolParam(required=false,description="Explicit earlier schema registry version") Integer registryBefore,
            @ToolParam(required=false,description="Explicit later schema registry version") Integer registryAfter) throws Exception {
        var repo=allowed(repository);
        if(!exactCommit(beforeCommit)||!exactCommit(afterCommit))throw new IllegalArgumentException("both exact commits are required");
        int start=offset==null?0:offset;
        if(start<0)throw new IllegalArgumentException("offset must be nonnegative");
        var before=repos.resolveGeneration(team(),repo.id(),beforeCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        var after=repos.resolveGeneration(team(),repo.id(),afterCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        if(before==null||after==null)return ToolResponses.unavailable(repo.key(),"NOT_INDEXED");
        boolean registryRequested=registrySubject!=null||registryBefore!=null||registryAfter!=null;
        if(registryRequested&&(registrySubject==null||registryBefore==null||registryAfter==null))
            throw new IllegalArgumentException("both explicit registry versions and their subject are required");
        if(openApiPath==null) {
            var result=contractDiff(repo,before,after,start);
            if(registryRequested)result.put("registryEvidence",com.wynk.codecontext.port.contract.compat.SchemaRegistryEvidence.read(
                    objectMapper,schemaRegistryUrl,schemaRegistryHosts,schemaRegistryBindings,schemaRegistryAuthorization,
                    repo.key(),registrySubject,registryBefore,registryAfter));
            result.put("resolvedRevision",java.util.Map.of("commit",after.commit(),"generation",after.generation().toString()));
            result.put("coverage",result.getOrDefault("status","COMPLETE"));
            result.put("provenance","CONTRACT_INDEX");
            result.putIfAbsent("truncated",false);
            result.putIfAbsent("results",result.getOrDefault("changes",List.of()));
            return result;
        }
        if(registryRequested)throw new IllegalArgumentException("select OpenAPI or schema registry evidence");
        if(openApiPath.length()>4096||!openApiPath.matches("(?i).+\\.(json|ya?ml)"))
            throw new IllegalArgumentException("OpenAPI path must identify a YAML or JSON document");
        var root=Path.of(repo.mirrorPath());
        String beforeCommitSha=before.commit();
        String afterCommitSha=after.commit();
        var result=new java.util.LinkedHashMap<String,Object>(
                com.wynk.codecontext.port.contract.compat.OpenApiDiff.compare(oasdiffExecutable,oasdiffSha256,objectMapper,
                    path -> readOpenApiSnapshot(root,beforeCommitSha,path),
                    path -> readOpenApiSnapshot(root,afterCommitSha,path),
                    openApiPath,start));
        result.put("repository",repo.key());result.put("beforeCommit",beforeCommitSha);result.put("afterCommit",afterCommitSha);
        result.put("path",openApiPath);
        result.put("resolvedRevision",java.util.Map.of("commit",after.commit(),"generation",after.generation().toString()));
        result.put("coverage",result.getOrDefault("status","COMPLETE"));
        result.put("provenance","OASDIFF");
        result.putIfAbsent("truncated",false);
        result.putIfAbsent("results",result.getOrDefault("changes",List.of()));
        return result;
    }

    private String readOpenApiSnapshot(Path root,String commit,String path) {
        if(path==null||path.isBlank()||path.contains("..")||path.startsWith("/")||path.contains(":"))return null;
        try {
            return git.readFileAtRevision(root,commit,path,1_048_576);
        } catch(Exception missing) {
            return null;
        }
    }

    private java.util.Map<String,Object> contractDiff(RepositoryRecord repo,RepositoryStore.GenerationRevision before,
            RepositoryStore.GenerationRevision after,int start) {
        var left=contractIndexes.atGeneration(repo.id(),before.generation()).orElse(null);
        var right=contractIndexes.atGeneration(repo.id(),after.generation()).orElse(null);
        var leftState=contractIndexes.freshness(left);
        var rightState=contractIndexes.freshness(right);
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repo.key());
        result.put("beforeCommit",before.commit()); result.put("afterCommit",after.commit());
        result.put("beforeGeneration",before.generation()); result.put("afterGeneration",after.generation());
        result.put("beforeIndex",leftState); result.put("afterIndex",rightState);
        result.put("compatibilityRulesVersion",compatibility.rulesVersion());
        if(leftState!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT
                ||rightState!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT) {
            result.put("status","INCOMPLETE");
            result.put("changes",List.of());
            return result;
        }
        var changes=compatibility.compare(left.index().exports(),right.index().exports());
        boolean incomplete=contractIndexes.hasCoverageGaps(left)||contractIndexes.hasCoverageGaps(right)
                ||changes.stream().anyMatch(change -> change.compatibility()==com.wynk.codecontext.port.contract.compat.CompatibilityModels.Compatibility.UNKNOWN);
        int from=Math.min(start,changes.size());
        int to=(int)Math.min((long)from+100,changes.size());
        result.put("status",incomplete?"PARTIAL":"COMPLETE");
        result.put("changes",changes.subList(from,to));
        result.put("truncated",to<changes.size());
        if(to<changes.size())result.put("nextOffset",to);
        return result;
    }

    @Tool(description="Return indexed changes and selected consumer impact for exact commits or a tracked pull request.")
    public java.util.Map<String,Object> pr_context(String repository,
            @ToolParam(required=false,description="Exact base commit when no tracked pull number is supplied") String baseCommit,
            @ToolParam(required=false,description="Exact head commit when no tracked pull number is supplied") String headCommit,
            @ToolParam(required=false,description="Tracked pull request number") Long pullNumber,
            @ToolParam(required=false,description="Return changed paths lexically after this path") String afterPath,
            @ToolParam(required=false,description="Consumer repository keys mapped to exact commit SHAs") java.util.Map<String,String> consumerCommits) throws Exception {
        var repo=allowed(repository);
        String knownMergeBase=null;
        Long providerRevision=null;
        if(pullNumber!=null) {
            if(pullNumber<1||baseCommit!=null||headCommit!=null)throw new IllegalArgumentException("select a pull request or both exact commits");
            var tracked=jdbc.queryForList("""
                SELECT pr.base_commit,pr.head_commit,pr.merge_base,pr.merge_result_commit,pr.state,pr.repository_revision FROM snapshot_pull_requests pr
                JOIN repositories r ON r.id=pr.repository_id AND r.enabled AND r.configuration_revision=pr.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE r.id=? AND pr.pull_number=?
                """,team(),repo.id(),pullNumber).stream().findFirst()
                    .orElseThrow(() -> new IllegalStateException("requested pull request is unavailable"));
            providerRevision=(Long)tracked.get("repository_revision");
            if(!"OPEN".equals(tracked.get("state"))) {
                var closed=new java.util.LinkedHashMap<String,Object>();
                closed.put("repository",repo.key());
                closed.put("pullNumber",pullNumber);
                closed.put("status",tracked.get("state"));
                closed.put("baseCommit",tracked.get("base_commit"));
                closed.put("headCommit",tracked.get("head_commit"));
                closed.put("mergeBase",tracked.get("merge_base"));
                closed.put("mergeResultCommit",tracked.get("merge_result_commit"));
                if(tracked.get("merge_result_commit") instanceof String mergeResult) {
                    var ready=repos.resolveGeneration(team(),repo.id(),mergeResult);
                    closed.put("mergeResultSnapshot",ready.isEmpty()
                            ?java.util.Map.of("status","NOT_READY","commit",mergeResult)
                            :java.util.Map.of("status","READY","commit",ready.get().commit(),
                                    "generation",ready.get().generation().toString(),
                                    "resolvedRevision",java.util.Map.of("commit",ready.get().commit(),
                                            "generation",ready.get().generation().toString())));
                } else {
                    closed.put("mergeResultSnapshot",java.util.Map.of("status","MERGE_RESULT_COMMIT_UNAVAILABLE"));
                }
                closed.put("coverage","INCOMPLETE");
                closed.put("provenance","PULL_REQUEST_SNAPSHOT");
                closed.put("truncated",false);
                closed.put("results",List.of());
                return closed;
            }
            baseCommit=(String)tracked.get("base_commit");
            headCommit=(String)tracked.get("head_commit");
            knownMergeBase=(String)tracked.get("merge_base");
        }
        if(!exactCommit(baseCommit)||!exactCommit(headCommit))throw new IllegalArgumentException("both exact commits are required");
        if(afterPath!=null&&afterPath.length()>4096)throw new IllegalArgumentException("path cursor is too long");
        var base=repos.resolveGeneration(team(),repo.id(),baseCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        var head=repos.resolveGeneration(team(),repo.id(),headCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        if(base==null||head==null)return ToolResponses.unavailable(repo.key(),"NOT_INDEXED");
        var mergeBases=knownMergeBase==null?git.mergeBases(Path.of(repo.mirrorPath()),base.commit(),head.commit()):List.of(knownMergeBase);
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repo.key());
        result.put("baseCommit",base.commit());
        result.put("headCommit",head.commit());
        result.put("mergeBases",mergeBases.stream().limit(20).toList());
        result.put("mergeBasesTruncated",mergeBases.size()>20);
        result.put("revisionOrigin",pullNumber==null?"CALLER_SUPPLIED":"SIGNED_PROVIDER_EVENT");
        result.put("resolvedRevision",java.util.Map.of("commit",head.commit(),"generation",head.generation().toString()));
        result.put("coverage","PARTIAL");
        result.put("provenance","INDEXED_DIFF");
        result.put("truncated",false);
        result.put("results",List.of());
        if(pullNumber!=null)result.put("pullNumber",pullNumber);
        if(mergeBases.size()!=1) {
            result.put("status",mergeBases.isEmpty()?"NO_MERGE_BASE":"AMBIGUOUS_MERGE_BASE");
            return result;
        }
        String mergeBase=mergeBases.getFirst();
        var baseline=mergeBase.equals(base.commit())?java.util.Optional.of(base):repos.resolveGeneration(team(),repo.id(),mergeBase);
        if(baseline.isEmpty()) {
            result.put("status","MERGE_BASE_NOT_INDEXED");
            return result;
        }
        Map<String,String> baseFiles=jdbc.query("SELECT file_path,blob_sha FROM generation_files WHERE generation_id=?",rs->{
            Map<String,String> m=new java.util.HashMap<>();while(rs.next())m.put(rs.getString(1),rs.getString(2));return m;
        },baseline.get().generation());
        Map<String,String> headFiles=jdbc.query("SELECT file_path,blob_sha FROM generation_files WHERE generation_id=?",rs->{
            Map<String,String> m=new java.util.HashMap<>();while(rs.next())m.put(rs.getString(1),rs.getString(2));return m;
        },head.generation());
        var delta=com.wynk.codecontext.index.PublishedFileDelta.between(baseFiles,headFiles);
        String cursor=afterPath==null?"":afterPath;
        var fileRows=new java.util.ArrayList<java.util.Map<String,Object>>();
        for(String path:delta.added())if(path.compareTo(cursor)>0)fileRows.add(fileChange(path,null,headFiles.get(path),"ADDED"));
        for(String path:delta.modified())if(path.compareTo(cursor)>0)fileRows.add(fileChange(path,baseFiles.get(path),headFiles.get(path),"MODIFIED"));
        for(String path:delta.deleted())if(path.compareTo(cursor)>0)fileRows.add(fileChange(path,baseFiles.get(path),null,"DELETED"));
        for(var move:delta.renamed()) {
            if(move.after().compareTo(cursor)>0||move.before().compareTo(cursor)>0) {
                var row=fileChange(move.after(),baseFiles.get(move.before()),headFiles.get(move.after()),"RENAMED");
                row.put("beforePath",move.before());
                row.put("afterPath",move.after());
                fileRows.add(row);
            }
        }
        fileRows.sort(java.util.Comparator.comparing(r->String.valueOf(r.get("path"))));
        boolean truncatedFiles=fileRows.size()>100;
        var page=fileRows.subList(0,Math.min(100,fileRows.size()));
        result.put("files",page);
        result.put("results",page);
        result.put("status",baseline.get().commit().equals(base.commit())?"COMPLETE":"PARTIAL");
        result.put("fileCoverage","INDEXED_FILES");
        result.put("truncated",truncatedFiles);
        result.put("overlayBase","MERGE_BASE");
        result.put("staleBaseFactsExcluded",!baseline.get().commit().equals(base.commit())||!baseline.get().generation().equals(base.generation()));
        if(truncatedFiles)result.put("nextPath",page.getLast().get("path"));
        var renameAfter=delta.renamed().stream().collect(java.util.stream.Collectors.toMap(
                com.wynk.codecontext.index.PublishedFileDelta.Move::after,
                com.wynk.codecontext.index.PublishedFileDelta.Move::before,(a,b)->a));
        var paths=page.stream().map(file -> (String)file.get("path")).toList();
        var classified=paths.isEmpty()?List.<java.util.Map<String,Object>>of():classifyPrSymbols(
                baseline.get().generation(),head.generation(),paths,renameAfter);
        result.put("definitionsInChangedFiles",classified.subList(0,Math.min(100,classified.size())));
        result.put("definitionsTruncated",classified.size()>100);
        result.put("symbolChangeSummary",java.util.Map.of(
                "added",classified.stream().filter(row->"ADDED".equals(row.get("change"))).count(),
                "modified",classified.stream().filter(row->"MODIFIED".equals(row.get("change"))).count(),
                "deleted",classified.stream().filter(row->"DELETED".equals(row.get("change"))).count(),
                "renamed",classified.stream().filter(row->"RENAMED".equals(row.get("change"))).count(),
                "unchanged",classified.stream().filter(row->"UNCHANGED".equals(row.get("change"))).count()));
        result.put("contracts",contractDiff(repo,baseline.get(),head,0));
        result.put("impact",impactAtRevisions(repo,baseline.get(),head,null,consumerCommits,1));
        var ownership=new java.util.ArrayList<java.util.Map<String,Object>>();
        for(String changedPath:paths) {
            var owners=git.codeOwners(Path.of(repo.mirrorPath()),head.commit(),changedPath);
            var row=new java.util.LinkedHashMap<String,Object>();
            row.put("path",changedPath);
            row.put("ownership",owners);
            ownership.add(row);
        }
        result.put("ownership",ownership.subList(0,Math.min(100,ownership.size())));
        result.put("ownershipTruncated",ownership.size()>100);
        result.put("applicableRules",applicableRules.resolve(Path.of(repo.mirrorPath()),head.commit(),paths));
        result.put("ruleCatalogueHints",ruleCatalogue==null?List.of():ruleCatalogue.hintsForPaths(team(),paths));
        result.put("providerMetadata",metadataPolicy.projectPullRequestMetadata(team(),repo,providerRevision,pullNumber,head.commit()));
        return result;
    }

    private static java.util.LinkedHashMap<String,Object> fileChange(String path,String before,String after,String change) {
        var row=new java.util.LinkedHashMap<String,Object>();
        row.put("path",path);
        row.put("before_blob",before);
        row.put("after_blob",after);
        row.put("change",change);
        return row;
    }

    private List<java.util.Map<String,Object>> classifyPrSymbols(UUID baseGeneration,UUID headGeneration,
                                                                  List<String> paths,java.util.Map<String,String> renameAfterToBefore) throws Exception {
        var headPaths=new java.util.LinkedHashSet<>(paths);
        var basePaths=new java.util.LinkedHashSet<>(paths);
        basePaths.addAll(renameAfterToBefore.values());
        var headJson=objectMapper.writeValueAsString(List.copyOf(headPaths));
        var baseJson=objectMapper.writeValueAsString(List.copyOf(basePaths));
        var classified=jdbc.queryForList("""
            WITH head_paths AS (SELECT jsonb_array_elements_text(?::jsonb) AS file_path),
                 base_paths AS (SELECT jsonb_array_elements_text(?::jsonb) AS file_path),
                 base_nodes AS (
                   SELECT n.file_path,n.symbol,n.qualified_name,n.start_line,n.end_line,n.node_type
                   FROM code_nodes n WHERE n.generation_id=? AND n.file_path IN (SELECT file_path FROM base_paths)),
                 head_nodes AS (
                   SELECT n.file_path,n.symbol,n.qualified_name,n.start_line,n.end_line,n.node_type
                   FROM code_nodes n WHERE n.generation_id=? AND n.file_path IN (SELECT file_path FROM head_paths))
            SELECT coalesce(h.file_path,b.file_path) AS file_path,
                   coalesce(h.symbol,b.symbol) AS symbol,
                   coalesce(h.qualified_name,b.qualified_name) AS qualified_name,
                   h.start_line AS head_start_line,h.end_line AS head_end_line,
                   b.start_line AS base_start_line,b.end_line AS base_end_line,
                   coalesce(h.node_type,b.node_type) AS node_type,
                   CASE WHEN b.qualified_name IS NULL THEN 'ADDED'
                        WHEN h.qualified_name IS NULL THEN 'DELETED'
                        WHEN h.start_line IS DISTINCT FROM b.start_line OR h.end_line IS DISTINCT FROM b.end_line THEN 'MODIFIED'
                        ELSE 'UNCHANGED' END AS change
            FROM base_nodes b
            FULL JOIN head_nodes h ON (
                  h.file_path=b.file_path
                  OR EXISTS (
                    SELECT 1 FROM jsonb_each_text(?::jsonb) ren(after_path, before_path)
                    WHERE ren.after_path=h.file_path AND ren.before_path=b.file_path
                  )
                )
              AND coalesce(h.qualified_name,h.symbol)=coalesce(b.qualified_name,b.symbol)
              AND h.node_type=b.node_type
            ORDER BY 1,2,3 LIMIT 101
            """,headJson,baseJson,baseGeneration,headGeneration,objectMapper.writeValueAsString(renameAfterToBefore));
        if(renameAfterToBefore.isEmpty())return classified;
        var out=new java.util.ArrayList<java.util.Map<String,Object>>();
        for(var row:classified) {
            String path=(String)row.get("file_path");
            String beforePath=renameAfterToBefore.get(path);
            if(beforePath!=null&&"ADDED".equals(row.get("change"))) {
                var renamed=new java.util.LinkedHashMap<>(row);
                renamed.put("change","RENAMED");
                renamed.put("beforePath",beforePath);
                renamed.put("afterPath",path);
                out.add(renamed);
            } else if(renameAfterToBefore.containsValue(path)&&"DELETED".equals(row.get("change"))) {
                continue;
            } else {
                out.add(row);
            }
        }
        return out;
    }

    @Tool(description="Return exact deployment revisions, version transitions and authorized service-level runtime evidence.")
    public java.util.Map<String,Object> incident_context(String repository,String service,String environment,String asOf,
            @ToolParam(required=false,description="Lookback hours between 1 and 168") Integer lookbackHours) {
        var repo=allowed(repository);
        java.time.Instant cutoff=java.time.Instant.parse(asOf);
        int hours=lookbackHours==null?24:lookbackHours;
        if(hours<1||hours>168||cutoff.isAfter(java.time.Instant.now())||
                cutoff.isBefore(java.time.Instant.EPOCH)||service==null||service.length()>128||
                environment==null||environment.length()>128)throw new IllegalArgumentException("invalid incident scope");
        var from=java.sql.Timestamp.from(cutoff.minus(java.time.Duration.ofHours(hours)));
        var to=java.sql.Timestamp.from(cutoff);
        var deployments=jdbc.queryForList("""
            SELECT d.id,d.service,d.environment,d.commit_sha AS commit,d.artifact_digest,d.started_at,d.ended_at,
                   (d.ended_at IS NULL OR d.ended_at>?) AS active_at_cutoff,generation.id AS generation,
                   CASE WHEN generation.id IS NULL THEN 'UNAVAILABLE' ELSE 'READY' END AS "snapshotStatus",
                   known_good.id AS good_deployment,known_good.commit AS good_commit,
                   known_good.event AS good_event,known_good.observed_at AS good_observed_at,
                   known_good.evidence_key AS good_evidence,known_good.generation AS good_generation
            FROM deployments d JOIN repositories r ON r.id=d.repository_id AND r.enabled AND r.configuration_revision=d.repository_revision
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            LEFT JOIN LATERAL (
                SELECT g.id FROM index_generations g WHERE g.repository_id=r.id AND g.repository_revision=r.configuration_revision
                  AND g.commit_sha=d.commit_sha AND %1$s
                ORDER BY g.generation DESC LIMIT 1
            ) generation ON true
            LEFT JOIN LATERAL (
                SELECT prior.id,prior.commit_sha AS commit,h.id AS event,h.observed_at,h.evidence_key,
                       prior_generation.id AS generation
                FROM deployments prior
                JOIN LATERAL (SELECT id,outcome,observed_at,evidence_key FROM deployment_health_events
                    WHERE deployment_id=prior.id AND observed_at<=? AND recorded_at<=?
                    ORDER BY observed_at DESC LIMIT 1) h ON h.outcome='GOOD'
                LEFT JOIN LATERAL (SELECT g.id FROM index_generations g WHERE g.repository_id=prior.repository_id
                    AND g.repository_revision=prior.repository_revision AND g.commit_sha=prior.commit_sha
                    AND %1$s ORDER BY g.generation DESC LIMIT 1) prior_generation ON true
                WHERE prior.repository_id=d.repository_id AND prior.repository_revision=d.repository_revision
                  AND prior.environment=d.environment AND prior.service=d.service
                  AND prior.commit_sha<>d.commit_sha AND prior.started_at<d.started_at AND prior.recorded_at<=?
                ORDER BY prior.started_at DESC,h.observed_at DESC,prior.id LIMIT 1
            ) known_good ON (d.ended_at IS NULL OR d.ended_at>?)
            WHERE d.repository_id=? AND d.service=? AND d.environment=? AND d.started_at<=?
              AND (d.ended_at IS NULL OR d.ended_at>?) AND d.recorded_at<=?
            ORDER BY d.started_at DESC,d.id LIMIT 51
            """.formatted(RepositoryStore.COMPLETE_GENERATION_SQL),to,team(),to,to,to,to,repo.id(),service,environment,to,from,to);
        var results=deployments.subList(0,Math.min(50,deployments.size()));
        for(var deployment:results) {
            if(deployment.get("generation") instanceof UUID generation && deployment.get("commit") instanceof String deployedCommit)
                deployment.put("resolvedRevision",java.util.Map.of("commit",deployedCommit,"generation",generation.toString()));
            var baseline=new java.util.LinkedHashMap<String,Object>();
            var good=deployment.remove("good_deployment");
            baseline.put("status",good==null?"UNAVAILABLE":"ATTESTED_GOOD");
            baseline.put("deployment",good);
            baseline.put("commit",deployment.remove("good_commit"));
            baseline.put("event",deployment.remove("good_event"));
            baseline.put("observedAt",deployment.remove("good_observed_at"));
            baseline.put("evidence",deployment.remove("good_evidence"));
            baseline.put("generation",deployment.remove("good_generation"));
            deployment.put("lastKnownGood",baseline);
        }
        var observations=jdbc.queryForList("""
            SELECT o.id,o.kind,o.destination,o.http_method,o.window_start,o.window_end,o.event_count,o.evidence_key,
                   o.event_count/EXTRACT(EPOCH FROM (o.window_end-o.window_start)) AS events_per_second,
                   s.service AS source_service,t.service AS destination_service,
                   sr.owner||'/'||sr.name AS source_repository,tr.owner||'/'||tr.name AS destination_repository,
                   s.commit_sha AS source_commit,t.commit_sha AS destination_commit,
                   s.artifact_digest AS source_artifact,t.artifact_digest AS destination_artifact,
                   'RUNTIME_OBSERVED_SERVICE_COMMUNICATION' AS evidence_type,static_routes.matches AS static_route_candidates
            FROM runtime_observations o
            JOIN deployments s ON s.id=o.source_deployment JOIN deployments t ON t.id=o.destination_deployment
            JOIN repositories sr ON sr.id=s.repository_id AND sr.enabled AND sr.configuration_revision=s.repository_revision
            JOIN repositories tr ON tr.id=t.repository_id AND tr.enabled AND tr.configuration_revision=t.repository_revision
            JOIN team_repository_access sa ON sa.repository_id=sr.id AND sa.team=?
            JOIN team_repository_access ta ON ta.repository_id=tr.id AND ta.team=?
            LEFT JOIN LATERAL (
                SELECT jsonb_agg(to_jsonb(route) ORDER BY route.canonical_key,route.file_path,route.line,route.id)::text AS matches
                FROM (
                    SELECT c.id,c.canonical_key,c.file_path,c.line,
                      (o.event_count>0 AND o.http_method IS NOT NULL
                       AND c.canonical_key='rest:'||lower(t.service)||':'||o.http_method||':'||o.destination
                       AND EXISTS (
                         SELECT 1 FROM contracts caller WHERE caller.generation_id=(
                           SELECT sg.id FROM index_generations sg WHERE sg.repository_id=s.repository_id
                             AND sg.repository_revision=s.repository_revision AND sg.commit_sha=s.commit_sha
                             AND (sg.published OR sg.snapshot_ready) ORDER BY sg.generation DESC LIMIT 1)
                           AND coalesce(caller.metadata->>'environment','*') IN ('*',s.environment)
                           AND coalesce(caller.metadata->>'provenance','DERIVED')<>'INFERRED'
                           AND caller.contract_type='REST' AND caller.role='IMPORT' AND caller.canonical_key=c.canonical_key
                       )) AS corroborated
                    FROM contracts c
                    WHERE c.generation_id=(
                        SELECT g.id FROM index_generations g WHERE g.repository_id=t.repository_id
                          AND g.repository_revision=t.repository_revision AND g.commit_sha=t.commit_sha
                          AND (g.published OR g.snapshot_ready) ORDER BY g.generation DESC LIMIT 1)
                      AND o.kind='HTTP_ROUTE' AND c.contract_type='REST' AND c.role='EXPORT'
                      -- Match path for both rest:<service>:<METHOD>:<path> and legacy rest:<METHOD>:<path>.
                      AND (o.http_method IS NULL OR c.canonical_key LIKE '%:'||o.http_method||':%')
                      AND right(c.canonical_key, length(o.destination)) = o.destination
                      AND substr(c.canonical_key, length(c.canonical_key) - length(o.destination), 1) = ':'
                    ORDER BY c.canonical_key,c.file_path,c.line,c.id LIMIT 6
                ) route
            ) static_routes ON true
            WHERE s.environment=? AND t.environment=s.environment AND o.window_end>? AND o.window_end<=?
              AND ((s.repository_id=? AND s.service=?) OR (t.repository_id=? AND t.service=?))
              AND o.recorded_at<=?
            ORDER BY o.window_end DESC,o.id LIMIT 101
            """,team(),team(),environment,from,to,repo.id(),service,repo.id(),service,to);
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("status",results.isEmpty()?"DEPLOYMENT_EVIDENCE_UNAVAILABLE":"EVIDENCE_AVAILABLE");
        result.put("repository",repo.key());result.put("environment",environment);result.put("service",service);
        result.put("asOf",cutoff.toString());result.put("lookbackHours",hours);
        result.put("deployments",results);
        var observationPage=observations.subList(0,Math.min(100,observations.size()));
        for(var observation:observationPage) {
            var raw=(String)observation.remove("static_route_candidates");
            var routes=raw==null?List.<tools.jackson.databind.JsonNode>of():objectMapper.readTree(raw).valueStream().toList();
            observation.put("staticRouteCandidates",routes.subList(0,Math.min(5,routes.size())));
            observation.put("staticRoutesTruncated",routes.size()>5);
            boolean http="HTTP_ROUTE".equals(String.valueOf(observation.get("kind")));
            boolean hasStatic=!routes.isEmpty();
            observation.put("edgeReconciliation",
                    routes.stream().anyMatch(route->route.path("corroborated").asBoolean(false))?"CONFIRMED_STATIC_AND_OBSERVED"
                            :hasStatic?"STATIC_ROUTE_CANDIDATES"
                            :http?"OBSERVED_ONLY"
                            :"OBSERVED_SERVICE_LEVEL");
        }
        result.put("runtimeObservations",observationPage);
        result.put("upstream",observationPage.stream().filter(row -> repo.key().equals(row.get("destination_repository"))
                && service.equals(row.get("destination_service"))).toList());
        result.put("downstream",observationPage.stream().filter(row -> repo.key().equals(row.get("source_repository"))
                && service.equals(row.get("source_service"))).toList());
        result.put("runtimeCoverage",observations.isEmpty()?"NO_AUTHORIZED_OBSERVATIONS_IN_WINDOW":"OBSERVED_SERVICE_LEVEL");
        result.put("truncated",deployments.size()>50||observations.size()>100);
        result.put("coverage",results.isEmpty()?"INCOMPLETE":"RUNTIME_EVIDENCE");
        result.put("provenance","DEPLOYMENT_AND_RUNTIME_OBSERVATIONS");
        result.put("results",results);
        result.put("providerMetadata",metadataPolicy.projectIncidentLinks(service));
        if(results.size()>1) {
            var candidate=results.getFirst();
            var prior=results.stream().skip(1).filter(row->!row.get("commit").equals(candidate.get("commit"))).findFirst();
            if(prior.isPresent()) {
                var earlier=prior.get();
                boolean attested=earlier.get("generation") instanceof UUID
                        && "READY".equals(String.valueOf(earlier.get("snapshotStatus")));
                var attestedRevision=new java.util.LinkedHashMap<String,Object>();
                attestedRevision.put("commit",earlier.get("commit"));
                attestedRevision.put("status",attested?"ATTESTED_INDEXED_REVISION":"UNATTESTED");
                attestedRevision.put("generation",earlier.get("generation")==null?null:earlier.get("generation").toString());
                attestedRevision.put("endedAt",earlier.get("ended_at")==null?null:String.valueOf(earlier.get("ended_at")));
                result.put("earlierAttestedRevision",attestedRevision);
                if(attested&&candidate.get("generation") instanceof UUID after)
                    result.put("recentDeploymentContractChanges",contractDiff(repo,
                            new RepositoryStore.GenerationRevision((UUID)earlier.get("generation"),(String)earlier.get("commit")),
                            new RepositoryStore.GenerationRevision(after,(String)candidate.get("commit")),0));
            }
        }
        return result;
    }

    @Tool(description="Return impact for an explicit provider base/head and selected consumer revisions, or use published default-branch analysis when no revisions are supplied.")
    public java.util.Map<String,Object> impact(String repository,
            @ToolParam(required=false,description="Contract key filter") String contract,
            @ToolParam(required=false,description="Exact provider base commit") String baseCommit,
            @ToolParam(required=false,description="Exact provider head commit") String headCommit,
            @ToolParam(required=false,description="Consumer repository keys mapped to exact commit SHAs") java.util.Map<String,String> consumerCommits,
            @ToolParam(required=false,description="Cross-repository hops, 1 to 3") Integer hops) {
        if(baseCommit==null&&headCommit==null&&consumerCommits==null&&hops==null)
            return impact_analysis(contract,repository,null,null);
        var repo=allowed(repository);
        if(!exactCommit(baseCommit)||!exactCommit(headCommit))throw new IllegalArgumentException("both exact provider commits are required");
        var before=repos.resolveGeneration(team(),repo.id(),baseCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        var after=repos.resolveGeneration(team(),repo.id(),headCommit,RepositoryStore.Capability.COMPLETE).orElse(null);
        if(before==null||after==null)return ToolResponses.unavailable(repo.key(),"NOT_INDEXED");
        return impactAtRevisions(repo,before,after,contract,consumerCommits,hops==null?1:hops);
    }

    private java.util.Map<String,Object> impactAtRevisions(RepositoryRecord repo, RepositoryStore.GenerationRevision before,
            RepositoryStore.GenerationRevision after,String contract,java.util.Map<String,String> consumerCommits,int hops) {
        if(hops<1||hops>3||consumerCommits!=null&&consumerCommits.size()>25)
            throw new IllegalArgumentException("impact supports 1 to 3 hops and at most 25 explicit consumers");
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("repository",repo.key());result.put("beforeCommit",before.commit());result.put("afterCommit",after.commit());
        result.put("crossRepositoryHops",hops);
        result.put("resolvedRevision",java.util.Map.of("commit",after.commit(),"generation",after.generation().toString()));
        result.put("coverage","PARTIAL");
        result.put("provenance","CONTRACT_GRAPH");
        result.put("truncated",false);
        result.put("results",List.of());
        var left=contractIndexes.atGeneration(repo.id(),before.generation()).orElse(null);
        var right=contractIndexes.atGeneration(repo.id(),after.generation()).orElse(null);
        if(contractIndexes.freshness(left)!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT
                ||contractIndexes.freshness(right)!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT) {
            result.put("status","PROVIDER_CONTRACT_INDEX_INCOMPLETE");
            return result;
        }
        var changes=compatibility.compare(left.index().exports(),right.index().exports()).stream()
                .filter(c -> contract==null||contract.isBlank()||c.contractKey().contains(contract)).toList();
        var unavailable=new java.util.ArrayList<java.util.Map<String,String>>();
        java.util.Map<UUID,UUID> consumers;
        if(consumerCommits==null) {
            // Self-sufficient Review path: discover authorized consumers at published default-branch revisions.
            result.put("consumerScope","AUTHORIZED_PUBLISHED_DEFAULT");
            result.put("revisionPolicy","PUBLISHED_DEFAULT_BRANCH");
            consumers=null;
        } else {
            result.put("consumerScope","EXPLICIT_COMMITS");
            result.put("revisionPolicy","CALLER_SUPPLIED");
            consumers=new java.util.LinkedHashMap<>();
            for(var request:consumerCommits.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList()) {
                if(!exactCommit(request.getValue()))throw new IllegalArgumentException("consumer revisions must be exact commits");
                var consumer=allowed(request.getKey());
                if(consumer.id().equals(repo.id()))throw new IllegalArgumentException("provider cannot be selected as its own consumer");
                var revision=repos.resolveGeneration(team(),consumer.id(),request.getValue());
                if(revision.isEmpty())unavailable.add(java.util.Map.of("repository",consumer.key(),"requestedCommit",request.getValue(),
                        "reason","SNAPSHOT_UNAVAILABLE"));
                else consumers.put(consumer.id(),revision.get().generation());
            }
        }
        var resolution=impactResolver.resolveAtRevisions(team(),left,right,changes,consumers,hops);
        if(consumers==null) {
            result.put("status",resolution.status().name());
            result.put("resolvedConsumerRevisions",resolution.impacted().stream().map(candidate -> java.util.Map.of(
                    "repository",candidate.repo().key(),"commit",candidate.commit(),
                    "generation",candidate.generationId().toString(),"freshness",candidate.freshness().name(),
                    "relationship",candidate.relationship())).toList());
        } else {
            result.put("status",consumers.isEmpty()&&!unavailable.isEmpty()?"CONSUMER_REVISIONS_UNRESOLVED"
                    :!unavailable.isEmpty()?"PARTIAL":resolution.status().name());
        }
        result.put("unavailableConsumerRevisions",unavailable);
        result.put("impactCandidates",resolution.impacted());
        result.put("results",resolution.impacted());
        result.put("semanticMethodImpacts",resolution.semanticMethodImpacts().stream().limit(200).toList());
        result.put("truncated",resolution.truncated()||resolution.semanticMethodImpacts().size()>200);
        result.put("skippedRepositories",resolution.skipped());
        result.put("contractGraph",resolution.graph());
        var generations=resolution.impacted().stream().collect(java.util.stream.Collectors.toMap(
                candidate->candidate.repo().key()+"@"+candidate.commit(),CrossRepoImpactResolver.Impacted::generationId,(a,b)->a));
        result.put("callerChains",new com.wynk.codecontext.port.contract.graph.PublishedCallerChainResolver(jdbc)
                .resolveAtRevisions(team(),resolution.semanticMethodImpacts().stream().limit(200).toList(),generations));
        return result;
    }

    @Tool(description="Compare published contract generations, classify supported changes, and return fresh, evidence-backed candidate consumers with completeness status. Optional oldSignature/newSignature classify a proposed method change without claiming definite breakage. Method-level consumer behavior is not inferred; results never block a review.")
    public java.util.Map<String,Object> impact_analysis(
            String contract,
            String repository,
            @ToolParam(required=false, description="Existing method/API signature for proposed-change classification") String oldSignature,
            @ToolParam(required=false, description="Proposed method/API signature for proposed-change classification") String newSignature){
        Timer.Sample sample=metrics.startMcp();
        boolean error=false;
        String outcome="COMPLETE";
        try {
            var result=new java.util.LinkedHashMap<String,Object>(
                    computeImpactAnalysis(contract,repository,oldSignature,newSignature));
            result.putIfAbsent("coverage",result.getOrDefault("status","UNKNOWN"));
            result.putIfAbsent("provenance","CONTRACT_INDEX");
            result.putIfAbsent("truncated",false);
            result.putIfAbsent("results",List.of());
            outcome=sanitizeOutcome(String.valueOf(result.get("coverage")));
            return result;
        }
        catch(SecurityException e) { error=true; outcome="ERROR"; throw e; }
        catch(Exception e) {
            error=true; outcome="ERROR";
            error=true;
            var failed=new java.util.LinkedHashMap<String,Object>();
            failed.put("status","FAILED");
            failed.put("blocking",false);
            failed.put("reason","Impact analysis could not be completed; consult platform logs.");
            failed.put("coverage","FAILED");
            failed.put("provenance","CONTRACT_INDEX");
            failed.put("truncated",false);
            failed.put("results",List.of());
            return failed;
        }
        finally { metrics.recordMcp(sample,error,"impact_analysis",outcome); }
    }

    private String coverageOf(String json) {
        try {
            var root=objectMapper.readTree(json);
            String coverage=root.path("coverage").asText(root.path("status").asText("COMPLETE"));
            return sanitizeOutcome(coverage);
        } catch(Exception ignored) {
            return "COMPLETE";
        }
    }

    private static String sanitizeOutcome(String coverage) {
        if(coverage==null||coverage.isBlank())return "COMPLETE";
        String normalized=coverage.trim().toUpperCase(java.util.Locale.ROOT);
        if(normalized.contains("ERROR")||normalized.contains("FAIL"))return "FAILED";
        if(normalized.contains("PARTIAL")||normalized.contains("INCOMPLETE"))return "PARTIAL";
        if(normalized.contains("UNAVAILABLE")||normalized.contains("NOT_INDEXED"))return "UNAVAILABLE";
        if(normalized.contains("NO_MATCH"))return "NO_MATCHES";
        return "COMPLETE";
    }

    private java.util.Map<String,Object> computeImpactAnalysis(String contract,String repository){
        return computeImpactAnalysis(contract,repository,null,null);
    }

    private java.util.Map<String,Object> computeImpactAnalysis(String contract,String repository,String oldSignature,String newSignature){
        RepositoryRecord r=allowed(repository);
        StoredIndex after=contractIndexes.published(r.id()).orElse(null);
        if(after==null) return java.util.Map.of("status","INCOMPLETE","blocking",false,"reason","No published contract index is available for the requested repository.","results",List.of());
        List<String> latestRequested=jdbc.query("SELECT commit_sha FROM index_jobs WHERE repository_id=? AND NOT isolated_snapshot ORDER BY created_at DESC LIMIT 1",(rs,n)->rs.getString(1),r.id());
        boolean pending=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM index_jobs WHERE repository_id=? AND NOT isolated_snapshot AND state IN ('QUEUED','RUNNING'))",Boolean.class,r.id()));
        if(pending||!latestRequested.isEmpty()&&!latestRequested.get(0).equals(after.index().commit())) {
            var stale=java.util.Map.of("status","STALE","blocking",false,"repository",r.key(),"indexedCommit",after.index().commit(),"requestedCommit",latestRequested.isEmpty()?"":latestRequested.get(0),"reason","The latest requested repository commit is not fully indexed; impact analysis is incomplete.","results",List.of());
            persistImpact(r,after,null,"STALE",stale);
            return stale;
        }
        StoredIndex before=contractIndexes.previousSuccessful(r.id(),after.generationNumber()).orElse(null);
        var beforeFreshness=before==null?com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.MISSING:contractIndexes.freshness(before);
        var afterFreshness=contractIndexes.freshness(after);
        if((before!=null&&beforeFreshness!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT)||afterFreshness!=com.wynk.codecontext.port.contract.ContractModels.IndexFreshness.CURRENT) {
            var stale=java.util.Map.of("status","STALE","blocking",false,"repository",r.key(),"beforeCommit",before==null?"":before.index().commit(),"afterCommit",after.index().commit(),"beforeGeneration",before==null?"":before.generationId(),"afterGeneration",after.generationId(),"reason","One or both contract generations were produced by stale, incomplete, or invalid extractor metadata.","results",List.of());
            persistImpact(r,after,before,"STALE",stale);
            return stale;
        }
        List<ContractChange> allChanges=compatibility.compare(before==null?List.of():before.index().exports(),after.index().exports());
        String needle=contract==null?"":contract.strip().toLowerCase(java.util.Locale.ROOT);
        List<ContractChange> changes=needle.isEmpty()?allChanges:allChanges.stream().filter(c->c.contractKey().toLowerCase(java.util.Locale.ROOT).contains(needle)||c.identity().qualifiedName()!=null&&c.identity().qualifiedName().toLowerCase(java.util.Locale.ROOT).contains(needle)).toList();
        if(changes.isEmpty()) {
            var noChange=java.util.Map.of("status","INCOMPLETE","blocking",false,"repository",r.key(),"beforeCommit",before==null?"":before.index().commit(),"afterCommit",after.index().commit(),"beforeGeneration",before==null?"":before.generationId(),"afterGeneration",after.generationId(),"reason",needle.isEmpty()?"No contract changes were detected between available generations; an empty change set is not a safety verdict.":"No detected contract change matches the requested filter; this is not a safety verdict.","results",List.of());
            persistImpact(r,after,before,"INCOMPLETE",noChange);
            return noChange;
        }
        var routingKeys=new java.util.LinkedHashSet<String>();
        for(ContractChange change:changes) routingKeys.addAll(MavenConsumerBridge.consumerMatchKeys(after.index(),change));
        CrossRepoImpactResolver.Resolution resolution;
        try { resolution=impactResolver.resolve(team(),r.id(),before==null?null:before.index(),after.index(),changes); }
        catch(Exception e) {
            var failed=java.util.Map.of("status","FAILED","blocking",false,"repository",r.key(),"beforeCommit",before==null?"":before.index().commit(),"afterCommit",after.index().commit(),"reason","The resolver failed; consult platform logs.","results",List.of());
            persistImpact(r,after,before,"FAILED",failed);
            return failed;
        }
        var callerChains=new com.wynk.codecontext.port.contract.graph.PublishedCallerChainResolver(jdbc)
                .resolve(team(),resolution.semanticMethodImpacts(),resolution.impacted().stream().collect(java.util.stream.Collectors.toMap(
                        candidate->candidate.repo().key()+"@"+candidate.commit(),CrossRepoImpactResolver.Impacted::generationId)));
        // Capture the immutable published consumer generations for this analysis before scheduling
        // refresh jobs. A newly queued refresh must not make the generation being analyzed appear
        // stale midway through the same request.
        var refreshRequest=contractRefresher.refreshRelevant(team(),r.id(),after.generationId(),routingKeys);
        boolean unknown=changes.stream().anyMatch(c->c.compatibility()==com.wynk.codecontext.port.contract.compat.CompatibilityModels.Compatibility.UNKNOWN);
        boolean breakingConsumerCandidate=changes.stream().anyMatch(ContractChange::isBreaking)&&resolution.impacted().stream().anyMatch(i->"DIRECT".equals(i.relationship()));
        var methodEvidence = collectMethodEvidence(resolution.impacted(), changes);
        String status=before==null?"INCOMPLETE":(unknown||contractIndexes.hasCoverageGaps(after)||contractIndexes.hasCoverageGaps(before)||refreshRequest.scheduled()>0||breakingConsumerCandidate||!methodEvidence.complete()||!resolution.semanticMethodImpacts().isEmpty())&&resolution.status()==AnalysisStatus.COMPLETE?"PARTIAL":resolution.status().name();
        var result=new java.util.LinkedHashMap<String,Object>();
        result.put("status",status); result.put("blocking",false); result.put("repository",r.key());
        result.put("beforeCommit",before==null?null:before.index().commit()); result.put("afterCommit",after.index().commit());
        result.put("beforeGeneration",before==null?null:before.generationId()); result.put("afterGeneration",after.generationId());
        result.put("compatibilityRulesVersion",compatibility.rulesVersion()); result.put("candidateCount",resolution.candidateCount());
        result.put("truncated",resolution.truncated()); result.put("changes",changes); result.put("impactCandidates",resolution.impacted());
        result.put("methodLevelEvidence", methodEvidence.evidence());
        result.put("methodLevelAnalysis", methodEvidence.complete() ? "COMPLETE_FOR_SUPPORTED_JAVA_FILES" : "INCOMPLETE");
        result.put("methodLevelAnalysisComplete", methodEvidence.complete());
        result.put("semanticMethodImpacts",resolution.semanticMethodImpacts());
        result.put("publishedCallerChains",callerChains);
        result.put("intraRepositoryCallerChainsSupported",true);
        result.put("skippedRepositories",resolution.skipped()); result.put("contractGraph",resolution.graph());
        result.put("unknownCompatibilityPresent",unknown);
        result.put("confirmedConsumerBreakage",false); result.put("consumerBehaviorAnalysis","NOT_RUN");
        result.put("safetyConclusion","NO_AUTOMATIC_SAFETY_CONCLUSION");
        boolean hasIndirectContractCandidates=resolution.impacted().stream().anyMatch(i->"INDIRECT_CANDIDATE".equals(i.relationship()));
        result.put("contractHopBound",3);
        result.put("methodChainMultiHopSupported",false);
        result.put("indirectContractCandidatesPresent",hasIndirectContractCandidates);
        result.put("analysisCompletenessFlags",java.util.List.of(
                hasIndirectContractCandidates?"INDIRECT_CONTRACT_REEXPORT_CANDIDATES":"DIRECT_CONTRACT_MATCHES_ONLY",
                "METHOD_LEVEL_DIRECT_EDGES_ONLY",
                "METHOD_CHAIN_MULTI_HOP_UNSUPPORTED"));
        if(oldSignature!=null&&!oldSignature.isBlank()||newSignature!=null&&!newSignature.isBlank()) {
            var proposed=com.wynk.codecontext.port.contract.graph.ProposedChangeClassifier.classify(oldSignature,newSignature);
            result.put("proposedChange",java.util.Map.of(
                    "oldSignature",oldSignature==null?"":oldSignature,
                    "newSignature",newSignature==null?"":newSignature,
                    "kind",proposed.kind().name(),
                    "impactClass",proposed.impactClass(),
                    "explanation",proposed.explanation(),
                    "confirmedBreakage",false));
        }
        result.put("completenessScope","Contract generation comparison, team-scoped Maven dependency routing, exact V5 Java semantic method references, and Kotlin compiler JVM call edges where dependency artifacts and provider symbols are available; Kotlin source compatibility stays UNKNOWN; results remain informational.");
        result.put("consumerRefreshScheduled",refreshRequest.scheduled()); result.put("consumerRefreshTruncated",refreshRequest.truncated());
        result.put("limitations",List.of("Results are informational and do not block reviews.","Removed provider signatures matching a consumer's resolved V5 edge are reported as potential upgrade impact, not as current breakage.","Kotlin JVM binary edges from the compiler analyzer are reported when present; Kotlin source compatibility (inline, suspend, defaults, nullability, exact source mappings) remains UNKNOWN and never proves safety.","Published intra-repository caller chains are bounded advisory reachability evidence; arbitrary cross-repository method-chain propagation remains unsupported.","Repositories outside the authenticated team's access scope are not searched.","Proposed-change classification distinguishes potential binary incompatibility from behavioural unknowns; it never claims definite runtime breakage."));
        persistImpact(r,after,before,status,result);
        return result;
    }

    private MethodEvidence collectMethodEvidence(List<CrossRepoImpactResolver.Impacted> impacted, List<ContractChange> changes) {
        var rows = new java.util.ArrayList<java.util.Map<String,Object>>(); boolean complete = true;
        for (var candidate : impacted) {
            RepositoryRecord consumer = repos.find(candidate.repo().owner(), candidate.repo().name()).orElse(null);
            if (consumer == null || !repos.findAccessible(team()).stream().anyMatch(x -> x.id().equals(consumer.id()))) { complete = false; continue; }
            for (String file : candidate.files()) {
                if (file == null || !(file.endsWith(".java"))) { complete = false; continue; }
                try {
                    String source = git.readFileAtRevision(Path.of(consumer.mirrorPath()), candidate.commit(), file, 1_048_576);
                    for (ContractChange change : changes) {
                        if (!candidate.contractKeys().contains(change.contractKey())) continue;
                        var id = change.identity(); var names = new java.util.LinkedHashSet<String>();
                        if (id.operation() != null) names.add(id.operation());
                        if (id.name() != null && id.type() != com.wynk.codecontext.port.contract.ContractModels.ContractType.MAVEN) names.add(id.name());
                        if (names.isEmpty()) { complete = false; continue; }
                        var parsed = JavaCallSiteAnalyzer.analyze(file, source, names);
                        if (!parsed.complete()) { complete = false; continue; }
                        for (var call : parsed.callSites()) {
                            var row = new java.util.LinkedHashMap<String,Object>();
                            row.put("repository", candidate.repo().key()); row.put("commit", candidate.commit()); row.put("filePath", file);
                            row.put("class", call.className()); row.put("method", call.methodName()); row.put("startLine", call.startLine()); row.put("endLine", call.endLine());
                            row.put("source", call.source()); row.put("referencedContract", change.contractKey());
                            row.put("dependencyVersion", dependencyVersion(candidate.generationId(), file, change.contractKey()));
                            row.put("relationship", candidate.relationship()); row.put("evidenceType", "DETERMINISTIC_JAVA_SYNTAX_CALL_SITE");
                            row.put("confidence", "MEDIUM"); row.put("compatibilityClassification", change.compatibility().name());
                            row.put("analysisCompleteness", candidate.freshness().name().equals("CURRENT") ? "SOURCE_PARSED" : "STALE_INDEX");
                            row.put("impactConclusion", "POTENTIAL_IMPACT_CANDIDATE"); rows.add(row);
                        }
                    }
                } catch (Exception e) { complete = false; }
            }
        }
        return new MethodEvidence(List.copyOf(rows), complete);
    }
    private String dependencyVersion(UUID generation, String file, String contractKey) {
        List<String> versions = jdbc.query("SELECT DISTINCT dependency_version FROM contracts WHERE generation_id=? AND role='IMPORT' AND file_path=? AND canonical_key=? AND dependency_version IS NOT NULL",
                (rs, n) -> rs.getString(1), generation, file, contractKey);
        return versions.size() == 1 ? versions.get(0) : null;
    }
    private record MethodEvidence(List<java.util.Map<String,Object>> evidence, boolean complete) {}

    private void persistImpact(RepositoryRecord repo,StoredIndex after,StoredIndex before,String status,Object result) {
        try {
            String json=objectMapper.writeValueAsString(result);
            jdbc.update("INSERT INTO cross_repo_impact_analyses(team,origin_repository_id,before_generation_id,after_generation_id,before_commit,after_commit,analysis_status,result) VALUES(?,?,?,?,?,?,?,?::jsonb) ON CONFLICT(team,origin_repository_id,after_generation_id) DO UPDATE SET before_generation_id=excluded.before_generation_id,before_commit=excluded.before_commit,analysis_status=excluded.analysis_status,result=excluded.result,created_at=now()",
                    team(),repo.id(),before==null?null:before.generationId(),after.generationId(),before==null?null:before.index().commit(),after.index().commit(),status,json);
        } catch(Exception e) { throw new IllegalStateException("failed to persist cross-repository impact result",e); }
    }
}
