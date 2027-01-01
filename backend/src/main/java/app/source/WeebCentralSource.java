package app.source;

import org.springframework.stereotype.Component;

/** Exposes WeebCentralAdapter as the madoxmanga source madox-weebcentral. */
@Component
public class WeebCentralSource extends RemoteSource {

    public WeebCentralSource(WeebCentralAdapter adapter, SourceProperties props) {
        super("madox-weebcentral", "weebcentral", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (Weeb Central)";
    }
}
