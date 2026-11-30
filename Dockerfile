FROM eclipse-temurin:17-jdk AS build
WORKDIR /build
COPY src ./src
COPY controller ./src/grocerystore/controller
COPY lib ./lib
RUN find src -type f -name '*.java' | sort > sources.txt \
    && javac -encoding UTF-8 -cp 'lib/*' -d out @sources.txt

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/out ./out
COPY --from=build /build/lib ./lib
COPY railway-app/grocerystore-web-main ./grocerystore-web-main
COPY railway-app/database/schema.sql ./database/schema.sql
ENV GROCERY_BIND_HOST=0.0.0.0 GROCERY_SECURE_COOKIES=true
EXPOSE 8080
USER 10001:10001
CMD ["java", "-cp", "out:lib/*", "grocerystore.Main"]
