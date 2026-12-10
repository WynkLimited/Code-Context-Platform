FROM ghcr.io/sourcegraph/zoekt:0.0.0-20261209204717-f1cdc96a6912@sha256:0ef05ce45089f2849d5fa76e47bd5efb886617dcb0e31717b8825c129ba0a4ec AS zoekt-tools
FROM maven:3.9.11-eclipse-temurin-21@sha256:6fdc855a6ed81d288ca7ca37ac6ff5e9308b612485c0801d70b25a858c83d237 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q -DskipTests dependency:go-offline
RUN curl -fL --retry 3 https://github.com/JetBrains/kotlin/releases/download/v2.2.21/kotlin-compiler-2.2.21.zip -o /tmp/kotlin.zip \
    && echo "a623871f1cd9c938946948b70ef9170879f0758043885bbd30c32f024e511714  /tmp/kotlin.zip" | sha256sum -c - \
    && mkdir -p /opt/kotlin && cd /opt/kotlin && jar xf /tmp/kotlin.zip && chmod +x kotlinc/bin/* && rm -f kotlinc/lib/kotlin-main-kts.jar
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jdk-noble@sha256:43151467884a80872f6b3683c08969a8d07188ce3d0c357da52bb7e931c350c1
RUN apt-get update && apt-get install -y --no-install-recommends git python3 python3-venv ca-certificates gosu \
    && apt-get install -y --only-upgrade libc6 libc-bin \
    && dpkg --compare-versions "$(dpkg-query -W -f='${Version}' libc-bin)" ge 2.39-0ubuntu8.13 \
    && rm -rf /var/lib/apt/lists/* \
    && python3 -m venv /opt/graphify && /opt/graphify/bin/pip install --no-cache-dir 'graphifyy[ollama]==0.9.118' \
    && groupadd --system --gid 10001 context && useradd --system --uid 10001 --gid 10001 --home-dir /nonexistent context \
    && mkdir -p /app /var/lib/code-context/repos /var/lib/code-context/zoekt /fixtures \
    && chown -R 10001:10001 /app /var/lib/code-context
COPY --from=build /opt/kotlin/kotlinc /opt/kotlinc
ENV KOTLIN_COMPILER=/opt/kotlinc/bin/kotlinc
COPY --from=build /build/target/code-context-platform-0.1.0-SNAPSHOT.jar /app/app.jar
COPY --from=zoekt-tools /usr/local/bin/zoekt-git-index /usr/local/bin/zoekt-git-index
COPY --from=zoekt-tools /usr/local/bin/zoekt-local-sync /usr/local/bin/zoekt-local-sync
COPY scripts/container-entrypoint.sh /usr/local/bin/container-entrypoint.sh
COPY scripts/ci/run-isolated-kotlinc.sh /opt/ccp/bin/run-isolated-kotlinc.sh
COPY scripts/ci/run-isolated-scip-java.sh /opt/ccp/bin/run-isolated-scip-java.sh
COPY scripts/ci/scip-outbox-producer.sh /opt/ccp/bin/scip-outbox-producer.sh
RUN chmod 0755 /usr/local/bin/container-entrypoint.sh /opt/ccp/bin/run-isolated-kotlinc.sh /opt/ccp/bin/run-isolated-scip-java.sh /opt/ccp/bin/scip-outbox-producer.sh
ENV CCP_ISOLATED_KOTLINC_SCRIPT=/opt/ccp/bin/run-isolated-kotlinc.sh
ENV KOTLIN_COMPILER_ISOLATION=required
ENV PATH="/opt/graphify/bin:/usr/local/bin:${PATH}"
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/container-entrypoint.sh"]
