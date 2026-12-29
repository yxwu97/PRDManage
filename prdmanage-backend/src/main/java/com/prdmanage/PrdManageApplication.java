package com.prdmanage;

import com.prdmanage.config.DatabaseMigration;
import com.prdmanage.module.auth.AdminBootstrap;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = {FlywayAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class})
public class PrdManageApplication {

    public static void main(String[] args) throws java.io.IOException {
        if (args.length > 0 && "--review-cutover".equals(args[0])) {
            com.prdmanage.module.performance.review.ReviewCutoverCommand.run(args);
            return;
        }
        if (args.length == 1 && "--migrate-only".equals(args[0])) {
            DatabaseMigration.run(System.getenv());
            return;
        }
        if (args.length == 1 && "--bootstrap-admin".equals(args[0])) {
            System.exit(AdminBootstrap.run(System.getenv(), System.console()));
            return;
        }
        var application = new SpringApplication(PrdManageApplication.class);
        application.setDefaultProperties(java.util.Map.of("prdmanage.normal-web", "true"));
        application.run(args);
    }
}
