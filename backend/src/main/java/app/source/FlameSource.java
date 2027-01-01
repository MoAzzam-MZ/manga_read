package app.source;

import org.springframework.stereotype.Component;

/** Exposes FlameAdapter as the madoxmanga source madox-flame. */
@Component
public class FlameSource extends RemoteSource {

    public FlameSource(FlameAdapter adapter, SourceProperties props) {
        super("madox-flame", "flame", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Flame Comics)";
    }
}
