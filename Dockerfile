FROM node:22.18.0-alpine AS ui
WORKDIR /src
COPY app/package*.json ./
RUN npm ci --ignore-scripts
COPY app/ui ./ui
RUN npm run build
FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /src
COPY app/pom.xml .
COPY app/src/main ./src/main
RUN mvn -B -ntp package -DskipTests
FROM eclipse-temurin:21-jre-alpine
WORKDIR /desk
COPY --from=build /src/target/classes /desk/app/target/classes
COPY --from=build /src/target/dependency /desk/app/target/dependency
COPY --from=ui /src/target/desk.js /desk/app/target/desk.js
COPY app/ui/index.html app/ui/desk.css ./app/ui/
COPY frontend/emprise.svg frontend/support.svg frontend/style.css frontend/react*.js frontend/*LICENSE.txt ./frontend/
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["java","-cp","app/target/classes:app/target/dependency/*","desk.Server"]
CMD ["web"]
