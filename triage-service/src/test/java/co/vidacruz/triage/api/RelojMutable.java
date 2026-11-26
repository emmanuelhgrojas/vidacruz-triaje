package co.vidacruz.triage.api;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/** Reloj controlable para probar SLA y reportes sin esperar tiempo real. */
public class RelojMutable extends Clock {

    private final AtomicReference<Instant> ahora;

    public RelojMutable(Instant inicial) {
        this.ahora = new AtomicReference<>(inicial);
    }

    public void fijar(Instant instante) {
        ahora.set(instante);
    }

    public void avanzar(Duration duracion) {
        ahora.updateAndGet(i -> i.plus(duracion));
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return ahora.get();
    }
}
