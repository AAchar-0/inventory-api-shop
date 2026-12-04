package io.github.aachar0.inventoryapi.service;

import io.github.aachar0.inventoryapi.config.AppProperties;
import io.github.aachar0.inventoryapi.domain.Role;
import io.github.aachar0.inventoryapi.domain.User;
import io.github.aachar0.inventoryapi.dto.AuthDtos.AuthResponse;
import io.github.aachar0.inventoryapi.dto.AuthDtos.LoginRequest;
import io.github.aachar0.inventoryapi.dto.AuthDtos.RegisterRequest;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.ConflictException;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.ForbiddenException;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.TooManyRequestsException;
import io.github.aachar0.inventoryapi.exception.ApiExceptions.UnauthorizedException;
import io.github.aachar0.inventoryapi.repository.UserRepository;
import io.github.aachar0.inventoryapi.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Registration and login. Business rules live in services; controllers stay thin. */
@Service
public class AuthService {

    /** After this many wrong passwords for one username, logins for it are paused for LOCK_MILLIS. */
    private static final int MAX_FAILURES = 8;
    private static final long LOCK_MILLIS = 10 * 60 * 1000L;

    private record Failures(int count, long since) { }

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AppProperties props;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();
    /** A real hash that matches nothing, so an unknown username takes as long to refuse as a wrong password. */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt, AppProperties props) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.props = props;
        this.dummyHash = encoder.encode("this-is-not-a-real-password");
    }

    /** Public registration always creates a STAFF user. Nobody can make themselves ADMIN. */
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (!props.registrationOpen()) {
            throw new ForbiddenException("Registration is closed. Ask an administrator for an account.");
        }
        if (users.existsByUsername(request.username())) {
            throw new ConflictException("Username is already taken");
        }
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) {
            throw new ConflictException("Email is already registered");
        }
        User saved = users.save(new User(request.username(), email, encoder.encode(request.password()), Role.STAFF));
        return jwt.issue(saved);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String key = request.username().trim().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Failures recent = failures.get(key);
        if (recent != null && now - recent.since() < LOCK_MILLIS && recent.count() >= MAX_FAILURES) {
            throw new TooManyRequestsException("Too many failed attempts. Wait 10 minutes and try again.");
        }
        // Same message and same work for "unknown user" and "wrong password": attackers learn nothing about which usernames exist.
        Optional<User> found = users.findByUsername(request.username());
        boolean matches = encoder.matches(request.password(), found.map(User::getPasswordHash).orElse(dummyHash));
        if (!matches || found.isEmpty()) {
            if (failures.size() > 50_000) {
                failures.clear(); // a flood of made-up names cannot fill the memory
            }
            failures.merge(key, new Failures(1, now),
                    (old, fresh) -> now - old.since() >= LOCK_MILLIS ? fresh : new Failures(old.count() + 1, old.since()));
            throw new UnauthorizedException("Invalid username or password");
        }
        failures.remove(key);
        return jwt.issue(found.get());
    }
}
