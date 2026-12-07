# Builds and runs the Java backend (no Maven needed - plain JDK + javac).
FROM eclipse-temurin:21-jdk
WORKDIR /app
COPY src/main/java /app/src
RUN javac -d classes $(find src -name '*.java')
# Render sets PORT; map it to our server's expected port via env
ENV PORT=8080
EXPOSE 8080
CMD ["java", "-cp", "classes", "api.BookingHttpServer"]
