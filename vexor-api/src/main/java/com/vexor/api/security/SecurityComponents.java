package com.vexor.api.security;

import com.vexor.domain.entity.UserAccount;
import com.vexor.domain.model.UserRole;
import com.vexor.domain.repository.UserAccountRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.UUID;

public final class SecurityComponents {
    private SecurityComponents() {}

    public static class VexorPrincipal implements UserDetails {
        private final UUID id;
        private final String email;
        private final String passwordHash;
        private final String githubUsername;
        private final UserRole role;
        private final List<GrantedAuthority> authorities;

        public VexorPrincipal(UserAccount account) {
            this.id = account.getId();
            this.email = account.getEmail();
            this.passwordHash = account.getPasswordHash();
            this.githubUsername = account.getGithubUsername();
            this.role = account.getRole();
            this.authorities = List.of(new SimpleGrantedAuthority(role.asAuthority()));
        }

        public UUID getId() { return id; }
        public String getEmail() { return email; }
        public String getGithubUsername() { return githubUsername; }
        public UserRole getRole() { return role; }
        @Override public Collection<? extends GrantedAuthority> getAuthorities() { return authorities; }
        @Override public String getPassword() { return passwordHash; }
        @Override public String getUsername() { return email; }
    }

    @Service
    public static class DbUserDetailsService implements UserDetailsService {
        private final UserAccountRepository repo;

        public DbUserDetailsService(UserAccountRepository repo) {
            this.repo = repo;
        }

        @Override
        public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
            return repo.findByEmail(email)
                    .map(VexorPrincipal::new)
                    .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
        }
    }

    @Service
    public static class JwtTokenService {
        private final SecretKey key;
        private final long expirationMs;

        public JwtTokenService(
                @Value("${vexor.jwt.secret}") String secret,
                @Value("${vexor.jwt.expiration-ms:86400000}") long expirationMs
        ) {
            this.key = deriveHmacKey(secret);
            this.expirationMs = expirationMs;
        }

        public String generate(VexorPrincipal principal) {
            Instant now = Instant.now();
            return Jwts.builder()
                    .subject(principal.getEmail())
                    .claim("uid", principal.getId().toString())
                    .claim("github", principal.getGithubUsername())
                    .claim("role", principal.getRole().name())
                    .issuedAt(Date.from(now))
                    .expiration(Date.from(now.plusMillis(expirationMs)))
                    .signWith(key)
                    .compact();
        }

        public Claims parse(String token) throws JwtException {
            return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        }

        public long getExpirationMs() { return expirationMs; }

        private static SecretKey deriveHmacKey(String secret) {
            byte[] bytes;
            try {
                bytes = Decoders.BASE64.decode(secret);
            } catch (IllegalArgumentException ex) {
                bytes = secret.getBytes(StandardCharsets.UTF_8);
            }
            if (bytes.length < 32) {
                try {
                    bytes = MessageDigest.getInstance("SHA-256").digest(bytes);
                } catch (NoSuchAlgorithmException e) {
                    throw new IllegalStateException(e);
                }
            }
            return Keys.hmacShaKeyFor(bytes);
        }
    }

    @Component
    public static class JwtFilter extends OncePerRequestFilter {
        private final JwtTokenService jwtService;
        private final DbUserDetailsService userDetailsService;

        public JwtFilter(JwtTokenService jwtService, DbUserDetailsService userDetailsService) {
            this.jwtService = jwtService;
            this.userDetailsService = userDetailsService;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
                throws ServletException, IOException {
            String header = req.getHeader(HttpHeaders.AUTHORIZATION);
            if (header != null && header.startsWith("Bearer ") && SecurityContextHolder.getContext().getAuthentication() == null) {
                try {
                    Claims claims = jwtService.parse(header.substring(7).trim());
                    UserDetails details = userDetailsService.loadUserByUsername(claims.getSubject());
                    UsernamePasswordAuthenticationToken auth =
                            new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(auth);
                } catch (JwtException | IllegalArgumentException ignored) {
                    SecurityContextHolder.clearContext();
                }
            }
            chain.doFilter(req, res);
        }
    }

    @Configuration
    @EnableWebSecurity
    @EnableMethodSecurity
    public static class WebSecurityConfig {

        @Bean
        public SecurityFilterChain filterChain(HttpSecurity http, JwtFilter jwtFilter) throws Exception {
            return http
                    .csrf(AbstractHttpConfigurer::disable)
                    .cors(Customizer.withDefaults())
                    .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                    .authorizeHttpRequests(auth -> auth
                            .requestMatchers("/", "/index.html", "/assets/**", "/favicon.ico").permitAll()
                            .requestMatchers("/api/v1/auth/**").permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/github").permitAll()
                            .requestMatchers("/actuator/**").permitAll()
                            .anyRequest().authenticated()
                    )
                    .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                    .build();
        }

        @Bean
        public PasswordEncoder passwordEncoder() {
            return new BCryptPasswordEncoder(12);
        }

        @Bean
        public AuthenticationManager authenticationManager(AuthenticationConfiguration cfg) throws Exception {
            return cfg.getAuthenticationManager();
        }

        @Bean
        public CorsConfigurationSource corsConfigurationSource() {
            CorsConfiguration cfg = new CorsConfiguration();
            cfg.setAllowedOriginPatterns(List.of("http://localhost:*", "http://127.0.0.1:*", "https://*"));
            cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            cfg.setAllowedHeaders(List.of("*"));
            cfg.setAllowCredentials(true);
            UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
            src.registerCorsConfiguration("/**", cfg);
            return src;
        }
    }
}
