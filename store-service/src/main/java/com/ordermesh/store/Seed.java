package com.ordermesh.store;

import io.quarkus.runtime.StartupEvent;
import io.quarkus.runtime.configuration.ConfigUtils;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.io.IOException;

/** Fills an empty catalogue with the sample products. */
@ApplicationScoped
public class Seed {
    @Transactional
    void onStart(@Observes StartupEvent event, EntityManager em) throws IOException {
        if (ConfigUtils.getProfiles().contains("test") || Product.count() > 0) return;
        try (var in = getClass().getResourceAsStream("/seed.sql")) {
            for (String line : new String(in.readAllBytes()).split("\n")) {
                if (!line.isBlank()) em.createNativeQuery(line.replace(";", "")).executeUpdate();
            }
        }
    }
}
