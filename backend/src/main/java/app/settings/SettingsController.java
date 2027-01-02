package app.settings;

import java.security.Principal;
import java.util.Set;

import app.auth.User;
import app.auth.UserRepository;
import app.common.exceptions.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Reader settings per user, persisted in the {@code settings} table.
 * <ul>
 *   <li>GET /settings — stored row, or defaults when none exists yet</li>
 *   <li>PUT /settings {readingDirection, fitMode, theme} — full replace, enums validated</li>
 * </ul>
 */
@RestController
public class SettingsController {

    public record SettingsView(String readingDirection, String fitMode, String theme) {}

    static final Set<String> DIRECTIONS = Set.of("LTR", "RTL");
    static final Set<String> FIT_MODES = Set.of("cover", "contain", "width");
    static final Set<String> THEMES = Set.of("dark", "light");
    static final SettingsView DEFAULTS = new SettingsView("LTR", "cover", "dark");

    private final SettingsRepository settings;
    private final UserRepository users;

    public SettingsController(SettingsRepository settings, UserRepository users) {
        this.settings = settings;
        this.users = users;
    }

    @GetMapping("/settings")
    public SettingsView get(Principal principal) {
        return settings.findById(userId(principal)).map(SettingsController::view).orElse(DEFAULTS);
    }

    @PutMapping("/settings")
    @Transactional
    public SettingsView put(Principal principal, @RequestBody SettingsView body) {
        if (body == null || body.readingDirection() == null || body.fitMode() == null || body.theme() == null
                || !DIRECTIONS.contains(body.readingDirection())
                || !FIT_MODES.contains(body.fitMode()) || !THEMES.contains(body.theme())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "readingDirection must be LTR|RTL, fitMode cover|contain|width, theme dark|light");
        }
        Long userId = userId(principal);
        SettingsEntity entity = settings.findById(userId).orElseGet(() -> {
            SettingsEntity fresh = new SettingsEntity();
            fresh.setUserId(userId);
            return fresh;
        });
        entity.setReadingDirection(body.readingDirection());
        entity.setFitMode(body.fitMode());
        entity.setTheme(body.theme());
        return view(settings.save(entity));
    }

    private Long userId(Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return users.findByUsername(principal.getName())
                .map(User::getId)
                .orElseThrow(() -> new NotFoundException("Unknown user: " + principal.getName()));
    }

    private static SettingsView view(SettingsEntity e) {
        return new SettingsView(e.getReadingDirection(), e.getFitMode(), e.getTheme());
    }
}
