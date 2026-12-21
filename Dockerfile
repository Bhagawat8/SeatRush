FROM node:24-bookworm-slim AS web
WORKDIR /web
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run lint && npm run build

FROM eclipse-temurin:21-jdk-jammy AS compile
WORKDIR /build
COPY backend/mvnw backend/pom.xml ./
COPY backend/.mvn/ .mvn/
RUN sh mvnw -B -ntp -DskipTests test-compile
COPY backend/src/main/ src/main/
COPY --from=web /web/dist/ src/main/resources/static/
RUN sh mvnw -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-jammy AS release
WORKDIR /app
COPY --from=compile /build/target/seatrush-*.jar /app/seatrush.jar
ENV SPRING_PROFILES_ACTIVE=showcase PORT=8080 \
    JAVA_TOOL_OPTIONS="-Xms64m -Xmx192m -XX:ActiveProcessorCount=2 -XX:+UseSerialGC -Xss512k -XX:MaxDirectMemorySize=32m -XX:+ExitOnOutOfMemoryError"
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/seatrush.jar"]
