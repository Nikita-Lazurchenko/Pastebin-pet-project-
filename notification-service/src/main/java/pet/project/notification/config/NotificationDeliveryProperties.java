package pet.project.notification.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "notification.delivery")
public class NotificationDeliveryProperties {
    private int maxAttempts = 3;
    private Duration initialBackoff = Duration.ofMillis(500);
    private double multiplier = 2.0;
    private Duration maxBackoff = Duration.ofSeconds(10);

    public Duration backoffAfterAttempt(int attempt) {
        long initialMillis = initialBackoff.toMillis();
        double factor = Math.pow(multiplier, Math.max(0, attempt - 1));
        long delay = Math.min(maxBackoff.toMillis(), Math.round(initialMillis * factor));
        return Duration.ofMillis(Math.max(0, delay));
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getInitialBackoff() {
        return initialBackoff;
    }

    public void setInitialBackoff(Duration initialBackoff) {
        this.initialBackoff = initialBackoff;
    }

    public double getMultiplier() {
        return multiplier;
    }

    public void setMultiplier(double multiplier) {
        this.multiplier = multiplier;
    }

    public Duration getMaxBackoff() {
        return maxBackoff;
    }

    public void setMaxBackoff(Duration maxBackoff) {
        this.maxBackoff = maxBackoff;
    }
}
