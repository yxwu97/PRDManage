FROM eclipse-temurin:21-jre-jammy
WORKDIR /opt/prdmanage
COPY prdmanage-backend/target/prdmanage-backend-*.jar application.jar
RUN mkdir -p /var/lib/prdmanage/private-files \
    && chmod 700 /var/lib/prdmanage/private-files \
    && chown -R 10001:10001 /var/lib/prdmanage
USER 10001:10001
ENV PRD_BIND_ADDRESS=0.0.0.0 PRD_FILES_ROOT=/var/lib/prdmanage/private-files
EXPOSE 18027
ENTRYPOINT ["java", "-jar", "application.jar"]
