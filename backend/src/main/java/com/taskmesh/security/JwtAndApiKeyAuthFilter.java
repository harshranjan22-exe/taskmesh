package com.taskmesh.security;

import com.taskmesh.auth.domain.ApiKeyEntity;
import com.taskmesh.auth.domain.UserEntity;
import com.taskmesh.auth.repository.ApiKeyRepository;
import com.taskmesh.auth.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Authenticates requests presenting either an Authorization Bearer JWT or an X-API-Key header.
 * Instantiated by SecurityConfig (not a @Component) so Spring Boot does not register it twice.
 */
public class JwtAndApiKeyAuthFilter extends OncePerRequestFilter {

    public static final String API_KEY_HEADER = "X-API-Key";
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final ApiKeyRepository apiKeyRepository;
    private final SecurityJsonErrorWriter errorWriter;
    private final Clock clock;

    public JwtAndApiKeyAuthFilter(
            JwtService jwtService,
            UserRepository userRepository,
            ApiKeyRepository apiKeyRepository,
            SecurityJsonErrorWriter errorWriter,
            Clock clock
    ) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.apiKeyRepository = apiKeyRepository;
        this.errorWriter = errorWriter;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        String apiKeyHeader = request.getHeader(API_KEY_HEADER);

        if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
            String token = authHeader.substring(BEARER_PREFIX.length()).trim();
            if (!authenticateJwt(token, request, response)) {
                return;
            }
        } else if (apiKeyHeader != null && !apiKeyHeader.isBlank()) {
            if (!authenticateApiKey(apiKeyHeader.trim(), request, response)) {
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private boolean authenticateJwt(String token, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            AuthenticatedPrincipal parsed = jwtService.parseToken(token);
            UserEntity user = userRepository.findById(parsed.userId()).orElse(null);
            if (user == null || !user.isEnabled()) {
                SecurityContextHolder.clearContext();
                errorWriter.writeError(response, HttpStatus.UNAUTHORIZED, "User account is disabled or missing",
                        request.getRequestURI());
                return false;
            }
            setAuthentication(new AuthenticatedPrincipal(user.getId(), user.getEmail(), user.getRole()));
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
            errorWriter.writeError(response, HttpStatus.UNAUTHORIZED, "Invalid or expired JWT token",
                    request.getRequestURI());
            return false;
        }
    }

    private boolean authenticateApiKey(String rawKey, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String hash = ApiKeyHashUtil.sha256Hex(rawKey);
        ApiKeyEntity apiKey = apiKeyRepository.findByKeyHashAndRevokedFalse(hash).orElse(null);
        if (apiKey == null || !apiKey.getUser().isEnabled()) {
            SecurityContextHolder.clearContext();
            errorWriter.writeError(response, HttpStatus.UNAUTHORIZED, "Invalid or revoked API key",
                    request.getRequestURI());
            return false;
        }

        Instant now = clock.instant();
        if (apiKey.getLastUsedAt() == null || apiKey.getLastUsedAt().isBefore(now.minusSeconds(60))) {
            apiKey.markUsed(now);
            apiKeyRepository.save(apiKey);
        }

        UserEntity user = apiKey.getUser();
        setAuthentication(new AuthenticatedPrincipal(user.getId(), user.getEmail(), user.getRole()));
        return true;
    }

    private void setAuthentication(AuthenticatedPrincipal principal) {
        List<SimpleGrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_" + principal.role().name())
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                principal, null, authorities
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
