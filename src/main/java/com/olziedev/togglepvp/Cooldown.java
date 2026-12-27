package com.olziedev.togglepvp;

import java.time.Duration;
import java.time.Instant;

public class Cooldown {
    private Instant time = Instant.MIN;
    private Duration delay = Duration.ZERO;

    public boolean hasExpired() {
        return delay.isZero() || hasExpired(Instant.now());
    }

    public boolean hasExpired(Instant now) {
        return delay.isZero() || getRemaining(now).isZero();
    }

    public void expire() {
        delay = Duration.ZERO;
        time = Instant.MIN;
    }

    public boolean tryCooldown(Duration nextDelay) {
        if (hasExpired()) {
            start(nextDelay);
            return true;
        }
        return false;
    }

    public Duration getRemaining() {
        return delay.isZero() ? Duration.ZERO : getRemaining(Instant.now());
    }

    public Duration getRemaining(Instant now) {
        if (delay.isZero()) return Duration.ZERO;
        if (now.plusMillis(10L).isBefore(time)) {
            time = Instant.MIN;
        }
        Duration remaining = Duration.between(now, time.plus(delay));
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    public void start(Duration delay) {
        setDuration(delay);
        time = Instant.now();
    }

    public Duration getDuration() {
        return delay;
    }

    public void setDuration(Duration delay) {
        this.delay = delay.isNegative() ? Duration.ZERO : delay;
    }
}
