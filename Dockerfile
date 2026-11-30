FROM eclipse-temurin:17-jdk AS build
WORKDIR /build
ADD https://codeload.github.com/tkdoan216/Grocery-Store/tar.gz/90ae4f528e59360c40a15d79ab73acb0b59a230e /tmp/grocery-source.tar.gz
RUN tar -xzf /tmp/grocery-source.tar.gz --strip-components=1 -C /build
COPY src/grocerystore/controller/ ./src/grocerystore/controller/
RUN find src -type f -name '*.java' | sort > sources.txt \
    && javac -encoding UTF-8 -cp 'lib/*' -d out @sources.txt

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/out ./out
COPY --from=build /build/lib ./lib
COPY --from=build /build/grocerystore-web-main ./grocerystore-web-main
COPY --from=build /build/database/schema.sql ./database/
ENV GROCERY_BIND_HOST=0.0.0.0 GROCERY_SECURE_COOKIES=true
EXPOSE 8080
USER 10001:10001
CMD ["java", "-cp", "out:lib/*", "grocerystore.Main"]
