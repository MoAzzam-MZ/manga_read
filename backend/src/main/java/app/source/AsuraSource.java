package app.source;

import org.springframework.stereotype.Component;

/** Exposes AsuraAdapter as the madoxmanga source madox-asura. */
@Component
public class AsuraSource extends RemoteSource {

    public AsuraSource(AsuraAdapter adapter, SourceProperties props) {
        super("madox-asura", "asura", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Asura Scans)";
    }
}
