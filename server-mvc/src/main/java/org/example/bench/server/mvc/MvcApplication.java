package org.example.bench.server.mvc;

import org.example.bench.support.StatsServer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring MVC server. Which option runs is selected with {@code --bench.option=<option>}; the matching
 * controller package is activated with {@code @ConditionalOnProperty} and the profile of the same name
 * (see application-*.properties) applies the thread configuration.
 */
@SpringBootApplication
public class MvcApplication {

    public static void main(String[] args) throws Exception {
        int statsPort = 0;
        String option = "imperative_platform";
        for (String a : args) {
            if (a.startsWith("--bench.stats-port=")) statsPort = Integer.parseInt(a.substring(a.indexOf('=') + 1));
            if (a.startsWith("--bench.option=")) option = a.substring(a.indexOf('=') + 1);
        }
        if (statsPort > 0) StatsServer.start(statsPort);
        SpringApplication app = new SpringApplication(MvcApplication.class);
        app.setAdditionalProfiles(option);
        app.addListeners((org.springframework.boot.context.event.ApplicationReadyEvent e) -> StatsServer.markReady());
        app.run(args);
    }
}
