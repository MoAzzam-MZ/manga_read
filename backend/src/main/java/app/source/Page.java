package app.source;

import java.util.List;

/**
 * A page of results. Kept dependency-free so every Source implementation can use it.
 */
public record Page<T>(List<T> content, int page, int size, long total) {}
