package kz.optibuy;

import org.springframework.boot.SpringApplication;

/**
 * Starts the application from the IDE against a throw-away PostgreSQL container
 * (no environment variables needed).
 */
public class TestOptiBuyApplication {

    public static void main(String[] args) {
        SpringApplication.from(OptiBuyApplication::main).with(TestcontainersConfiguration.class).run(args);
    }
}
