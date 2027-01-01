package app.source;

import org.springframework.stereotype.Component;

/** Exposes ComickAdapter as the madoxmanga source madox-comick. */
@Component
public class ComickSource extends RemoteSource {

    public ComickSource(ComickAdapter adapter, SourceProperties props) {
        super("madox-comick", "comick", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Comick)";
    }
}
