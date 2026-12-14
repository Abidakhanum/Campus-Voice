FROM eclipse-temurin:17-jdk

WORKDIR /app

COPY . .

RUN javac -d out Main.java Store.java Domain.java

EXPOSE 8080

CMD ["java", "-cp", "out", "Main"]