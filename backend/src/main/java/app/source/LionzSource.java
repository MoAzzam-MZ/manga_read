package app.source;

import org.springframework.stereotype.Component;

/** Exposes MadaraAdapter as the madoxmanga source madox-lionz. */
@Component
public class LionzSource extends RemoteSource {

    public LionzSource(MadaraAdapter adapter, SourceProperties props) {
        super("madox-lionz", "madara", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (مانجا ليونز)";
    }
}
