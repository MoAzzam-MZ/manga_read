package app.source;

import org.springframework.stereotype.Component;

/** Exposes MangaPillAdapter as the madoxmanga source madox-mangapill. */
@Component
public class MangaPillSource extends RemoteSource {

    public MangaPillSource(MangaPillAdapter adapter, SourceProperties props) {
        super("madox-mangapill", "mangapill", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (MangaPill)";
    }
}
