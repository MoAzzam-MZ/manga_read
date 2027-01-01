package app.library;

import java.util.List;

import app.common.exceptions.DuplicateResourceException;
import app.common.exceptions.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Categories. Deleting one only unlinks its library entries — the FK is
 * ON DELETE SET NULL, so entries are never removed with the category.
 */
@RestController
public class CategoryController {

    public record CategoryRequest(String name) {}

    private final CategoryRepository categories;

    public CategoryController(CategoryRepository categories) {
        this.categories = categories;
    }

    @GetMapping("/categories")
    public List<LibraryController.CategoryView> list() {
        return categories.findAll().stream()
                .map(c -> new LibraryController.CategoryView(c.getId(), c.getName()))
                .toList();
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public LibraryController.CategoryView create(@RequestBody CategoryRequest body) {
        String name = name(body);
        if (categories.findByNameIgnoreCase(name).isPresent()) {
            throw new DuplicateResourceException("Category already exists: " + name);
        }
        CategoryEntity entity = new CategoryEntity();
        entity.setName(name);
        CategoryEntity saved = categories.save(entity);
        return new LibraryController.CategoryView(saved.getId(), saved.getName());
    }

    @PatchMapping("/categories/{id}")
    public LibraryController.CategoryView rename(@PathVariable Long id, @RequestBody CategoryRequest body) {
        String name = name(body);
        CategoryEntity entity = categories.findById(id)
                .orElseThrow(() -> new NotFoundException("Unknown category: " + id));
        categories.findByNameIgnoreCase(name)
                .filter(other -> !other.getId().equals(id))
                .ifPresent(other -> {
                    throw new DuplicateResourceException("Category already exists: " + name);
                });
        entity.setName(name);
        CategoryEntity saved = categories.save(entity);
        return new LibraryController.CategoryView(saved.getId(), saved.getName());
    }

    @DeleteMapping("/categories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        if (!categories.existsById(id)) {
            throw new NotFoundException("Unknown category: " + id);
        }
        categories.deleteById(id);
    }

    private static String name(CategoryRequest body) {
        if (body == null || body.name() == null || body.name().isBlank() || body.name().length() > 100) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "name is required (1..100 chars)");
        }
        return body.name().trim();
    }
}
