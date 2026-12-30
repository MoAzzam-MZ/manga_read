package app.source;

import app.common.exceptions.NotFoundException;
import app.source.model.SourceEntity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;

/**
 * Collects every {@link Source} bean plus catalog rows synced from the index.
 * The controller only ever calls {@link #all()} and {@link #get(String)}, so
 * adding a source (new bean or new catalog row) needs no controller change.
 */
@Component
public class SourceRegistry {

    private final Map<String, Source> beans = new ConcurrentHashMap<>();
    private final SourceRepository catalog;
    private final AdapterRegistry adapters;
    private final Map<String, CircuitBreaker> breakers = new ConcurrentHashMap<>();
    private final SourceProperties props;

    public SourceRegistry(List<Source> beans, SourceRepository catalog,
                          AdapterRegistry adapters, SourceProperties props) {
        for (Source bean : beans) {
            this.beans.put(bean.id(), bean);
        }
        this.catalog = catalog;
        this.adapters = adapters;
        this.props = props;
    }

    public List<SourceInfo> all() {
        List<SourceInfo> infos = new ArrayList<>();
        for (Source bean : beans.values()) {
            infos.add(new SourceInfo(bean.id(), bean.name(), bean.type(), true, null, null));
        }
        catalog.findByActiveTrue().forEach(entity ->
                infos.add(new SourceInfo(entity.getId(), entity.getName(), entity.getType(), true,
                        entity.getIndexOrigin(), entity.getLang())));
        return infos;
    }

    /**
     * Paginated catalog view (admin-style). Filterable by lang and active. Unlike
     * {@link #all()}, this can surface inactive sources too.
     */
    public Page<SourceInfo> catalog(int page, int size, String lang, Boolean active) {
        List<SourceEntity> entities;
        if (lang != null && active != null) {
            entities = catalog.findByLangAndActive(lang, active);
        } else if (lang != null) {
            entities = catalog.findByLang(lang);
        } else if (active != null) {
            entities = catalog.findByActive(active);
        } else {
            entities = catalog.findAll();
        }
        int from = Math.min(page * size, entities.size());
        int to = Math.min(from + size, entities.size());
        List<SourceInfo> content = entities.subList(from, to).stream()
                .map(entity -> new SourceInfo(entity.getId(), entity.getName(), entity.getType(),
                        entity.getIsActive(), entity.getIndexOrigin(), entity.getLang()))
                .collect(Collectors.toList());
        return new Page<>(content, page, size, entities.size());
    }

    /**
     * Resolves a source by id. Local and other bean sources win; otherwise a remote
     * source is built from the catalog row. Throws {@link NotFoundException} for
     * unknown ids, never null.
     */
    public Source get(String id) {
        Source bean = beans.get(id);
        if (bean != null) {
            return bean;
        }
        var entity = catalog.findById(id)
                .filter(SourceEntity::getIsActive)
                .orElseThrow(() -> new NotFoundException("Unknown or inactive source: " + id));
        var adapter = adapters.get(entity.getType());
        if (adapter == null) {
            throw new NotFoundException("No adapter for source type: " + entity.getType());
        }
        return new RemoteSource(id, entity.getType(), adapter, breakerFor(id), props.getSourceTimeout().toMillis());
    }

    private CircuitBreaker breakerFor(String id) {
        return breakers.computeIfAbsent(id, k -> new CircuitBreaker());
    }

    /** Drops a source's breaker state so the next request is a fresh probe. */
    void resetBreaker(String id) {
        breakers.remove(id);
    }

    public record SourceInfo(String id, String name, String type, boolean active,
                             String indexOrigin, String lang) {}
}
