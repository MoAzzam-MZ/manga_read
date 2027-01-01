package app.source;

import org.springframework.stereotype.Component;

/** Exposes TeamXAdapter as the madoxmanga source madox-teamx. */
@Component
public class TeamXSource extends RemoteSource {

    public TeamXSource(TeamXAdapter adapter, SourceProperties props) {
        super("madox-teamx", "teamx", adapter, new CircuitBreaker(), props.getSourceTimeout().toMillis());
    }

    @Override
    public String name() {
        return "Madox (TeamX)";
    }
}
