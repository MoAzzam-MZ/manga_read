package app.source;

import org.springframework.stereotype.Component;

/** Exposes MadaraAdapter as the madoxmanga source madox-3asq. */
@Component
public class ThreeAsqSource extends RemoteSource {

    public ThreeAsqSource(MadaraAdapter adapter, SourceProperties props) {
        super("madox-3asq", "madara", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (مانجا العاشق 3asq)";
    }
}
