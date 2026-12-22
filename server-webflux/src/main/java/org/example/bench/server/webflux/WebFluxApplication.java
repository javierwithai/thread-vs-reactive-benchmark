package org.example.bench.server.webflux;

import org.example.bench.support.StatsServer;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;

/** Spring WebFlux (Netty) server; the option is selected with {@code --bench.option=<option>}. */
@SpringBootApplication
public class WebFluxApplication {

    public static void main(String[] args) throws Exception {
        int statsPort = 0;
        String option = "reactor_platform";
        for (String a : args) {
            if (a.startsWith("--bench.stats-port=")) statsPort = Integer.parseInt(a.substring(a.indexOf('=') + 1));
            if (a.startsWith("--bench.option=")) option = a.substring(a.indexOf('=') + 1);
        }
        if (statsPort > 0) StatsServer.start(statsPort);
        SpringApplication app = new SpringApplication(WebFluxApplication.class);
        app.setAdditionalProfiles(option);
        app.addListeners((ApplicationReadyEvent e) -> StatsServer.markReady());
        app.run(args);
    }
}
