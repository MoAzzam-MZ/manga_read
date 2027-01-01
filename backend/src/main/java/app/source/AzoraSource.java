package app.source;

import org.springframework.stereotype.Component;

/** Exposes IkenAdapter as the madoxmanga source madox-azora. */
@Component
public class AzoraSource extends RemoteSource {

    public AzoraSource(IkenAdapter adapter, SourceProperties props) {
        super("madox-azora", "iken", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Azora)";
    }
}
