# syntax=docker/dockerfile:1

# Stage 1: Build Spring Boot fat JAR using Maven Wrapper on Temurin JDK 21
FROM eclipse-temurin:21-jdk-jammy AS builder

WORKDIR /build

COPY mvnw pom.xml ./
COPY .mvn .mvn
COPY platform-common/pom.xml platform-common/pom.xml
COPY platform-auth/pom.xml platform-auth/pom.xml
COPY platform-ddzz/pom.xml platform-ddzz/pom.xml
COPY platform-deal/pom.xml platform-deal/pom.xml
COPY platform-ai/pom.xml platform-ai/pom.xml
COPY platform-bot/pom.xml platform-bot/pom.xml
COPY platform-room/pom.xml platform-room/pom.xml
COPY platform-score/pom.xml platform-score/pom.xml
COPY platform-mahjong/pom.xml platform-mahjong/pom.xml
COPY platform-holdem/pom.xml platform-holdem/pom.xml
COPY platform-blackjack/pom.xml platform-blackjack/pom.xml
COPY platform-baccarat/pom.xml platform-baccarat/pom.xml
COPY platform-slot/pom.xml platform-slot/pom.xml
COPY platform-lottery/pom.xml platform-lottery/pom.xml
COPY platform-roulette/pom.xml platform-roulette/pom.xml
COPY platform-admin/pom.xml platform-admin/pom.xml
COPY platform-stats/pom.xml platform-stats/pom.xml
COPY platform-bot/pom.xml platform-bot/pom.xml
COPY platform-boot/pom.xml platform-boot/pom.xml

RUN --mount=type=cache,target=/root/.m2 \
    sed -i 's/\r$//' mvnw && chmod +x mvnw \
    && ./mvnw -B -T 1C -pl platform-boot -am dependency:go-offline || true

COPY . .

RUN --mount=type=cache,target=/root/.m2 \
    sed -i 's/\r$//' mvnw && chmod +x mvnw \
    && ./mvnw -B -T 1C -pl platform-boot -am -DskipTests package \
    && cp platform-boot/target/platform-boot-*.jar /build/app.jar \
    && java -Djarmode=tools -jar /build/app.jar extract --layers --destination /build/extracted

# Stage 2: Minimal Temurin JRE 21 runtime running as non-root user
FROM eclipse-temurin:21-jre-jammy AS runtime

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl tzdata \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 1001 app \
    && useradd --system --uid 1001 --gid app --home-dir /app --shell /sbin/nologin app

WORKDIR /app

COPY --from=builder --chown=app:app /build/extracted/dependencies/ ./
COPY --from=builder --chown=app:app /build/extracted/spring-boot-loader/ ./
COPY --from=builder --chown=app:app /build/extracted/snapshot-dependencies/ ./
COPY --from=builder --chown=app:app /build/extracted/application/ ./

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=prod \
    SERVER_PORT=8081 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -XX:+TieredCompilation -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8081

USER app

HEALTHCHECK --interval=15s --timeout=5s --start-period=45s --retries=5 \
    CMD curl -fsS http://127.0.0.1:8081/actuator/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
