package app;

import app.config.ApplicationConfig;

public class Main {
    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "true");
        ApplicationConfig.startServer(7070);
    }
}
