package com.ontadev.spleef.game;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.Particle;

final class MatchParticles {
    private MatchParticles() {}

    static void smoke(Location position, int particles) {
        for (int i = 0; i < particles; i++) {
            double spread = particles == 1 ? 0 : .18;
            ThreadLocalRandom random = ThreadLocalRandom.current();
            Location puff = position.clone().add((random.nextDouble() - .5) * spread, i * .12,
                    (random.nextDouble() - .5) * spread);

            puff.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, puff, 0, 0, 1, 0, .045);
        }
    }

}
