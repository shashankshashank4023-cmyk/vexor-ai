package com.vexor.api.controller;

import com.vexor.analysis.rag.RagKnowledgeService;
import com.vexor.api.ratelimit.Bucket4jRateLimiter;
import com.vexor.api.security.HmacSignatureVerifier;
import com.vexor.api.security.SecurityComponents;
import com.vexor.api.security.WebhookSecretCipher;
import com.vexor.api.service.ReviewWorkflowService;
import com.vexor.api.service.WebhookIngestionService;
import com.vexor.api.sse.PipelineSseBroadcaster;
import com.vexor.domain.entity.MonitoredRepo;
import com.vexor.domain.entity.SecurityKnowledgeEntry;
import com.vexor.domain.entity.UserAccount;
import com.vexor.domain.exception.DuplicateResourceException;
import com.vexor.domain.exception.IllegalStageTransitionException;
import com.vexor.domain.exception.ResourceNotFoundException;
import com.vexor.domain.exception.SegregationOfDutiesException;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.model.UserRole;
import com.vexor.domain.repository.MonitoredRepoRepository;
import com.vexor.domain.repository.SecurityKnowledgeBaseRepository;
import com.vexor.domain.repository.UserAccountRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URI;
import java.util.UUID;

public final class ApiControllers {
    private ApiControllers() {}

    @RestController
    public static class StaticAssetController {
        @GetMapping("/favicon.ico")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void favicon() {}
    }

    @RestController
    @RequestMapping("/api/v1/webhooks")
    public static class WebhookController {
        private final WebhookIngestionService ingestionService;

        public WebhookController(WebhookIngestionService ingestionService) {
            this.ingestionService = ingestionService;
        }

        @PostMapping("/github")
        public ResponseEntity<WebhookIngestionService.WebhookAck> ingestGitHub(
                @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
                @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature256,
                @RequestBody byte[] rawPayload
        ) {
            WebhookIngestionService.WebhookAck ack = ingestionService.ingest(rawPayload, deliveryId, signature256);
            HttpStatus status = ack.deduplicated() ? HttpStatus.OK : HttpStatus.ACCEPTED;
            return ResponseEntity.status(status).body(ack);
        }
    }

    @RestController
    @RequestMapping("/api/v1/reviews")
    public static class ReviewController {
        public record SandboxRequest(@Size(max = 500) String title, @NotBlank String rawDiff) {}
        public record OverrideRequest(@NotBlank @Size(min = 10, max = 2000) String justification) {}

        private final ReviewWorkflowService workflowService;
        private final PipelineSseBroadcaster sseBroadcaster;

        public ReviewController(ReviewWorkflowService workflowService, PipelineSseBroadcaster sseBroadcaster) {
            this.workflowService = workflowService;
            this.sseBroadcaster = sseBroadcaster;
        }

        @GetMapping
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public Page<ReviewWorkflowService.ReviewSummaryView> list(
                @RequestParam(required = false) ReviewStage status,
                @PageableDefault(size = 25) Pageable pageable
        ) {
            return workflowService.listReviews(status, pageable);
        }

        @GetMapping("/metrics")
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public ReviewWorkflowService.DashboardMetricsView metrics() {
            return workflowService.getMetrics();
        }

        @GetMapping("/{id}")
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public ReviewWorkflowService.ReviewDetailView detail(@PathVariable UUID id) {
            return workflowService.getReview(id);
        }

        @PostMapping("/sandbox")
        @ResponseStatus(HttpStatus.ACCEPTED)
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public ReviewWorkflowService.ReviewDetailView submitSandbox(
                @Valid @RequestBody SandboxRequest request,
                @AuthenticationPrincipal SecurityComponents.VexorPrincipal principal
        ) {
            return workflowService.submitSandbox(request.title(), request.rawDiff(), principal);
        }

        @PatchMapping("/{id}/override")
        @PreAuthorize("hasRole('SECURITY_REVIEWER')")
        public ReviewWorkflowService.ReviewDetailView override(
                @PathVariable UUID id,
                @Valid @RequestBody OverrideRequest request,
                @AuthenticationPrincipal SecurityComponents.VexorPrincipal principal
        ) {
            return workflowService.overrideReview(id, request.justification(), principal);
        }

        @PatchMapping("/{id}/findings/{findingId}/simulate")
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public ReviewWorkflowService.ReviewDetailView simulatePatch(
                @PathVariable UUID id,
                @PathVariable UUID findingId,
                @RequestParam(defaultValue = "true") boolean applied
        ) {
            return workflowService.togglePatchSimulation(id, findingId, applied);
        }

        @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public SseEmitter streamReviewTelemetry(@PathVariable UUID id) {
            return sseBroadcaster.subscribeReview(id);
        }

        @GetMapping(value = "/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        @PreAuthorize("hasAnyRole('ADMIN', 'SECURITY_REVIEWER', 'DEVELOPER')")
        public SseEmitter streamAllTelemetry() {
            return sseBroadcaster.subscribeAll();
        }
    }

    @RestController
    @RequestMapping("/api/v1/auth")
    public static class AuthController {
        public record RegisterRequest(@NotBlank @Email String email, @NotBlank @Size(min = 8) String password, @NotBlank String githubUsername) {}
        public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}
        public record UserDto(UUID id, String email, String githubUsername, UserRole role) {}
        public record AuthResponse(String accessToken, long expiresInMs, UserDto user) {}

        private final UserAccountRepository userRepo;
        private final PasswordEncoder encoder;
        private final AuthenticationManager authManager;
        private final SecurityComponents.JwtTokenService jwtService;

        public AuthController(
                UserAccountRepository userRepo,
                PasswordEncoder encoder,
                AuthenticationManager authManager,
                SecurityComponents.JwtTokenService jwtService
        ) {
            this.userRepo = userRepo;
            this.encoder = encoder;
            this.authManager = authManager;
            this.jwtService = jwtService;
        }

        @PostMapping("/register")
        @ResponseStatus(HttpStatus.CREATED)
        public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
            String email = req.email().trim().toLowerCase();
            String github = req.githubUsername().trim();
            if (userRepo.existsByEmail(email)) {
                throw new DuplicateResourceException("Email already registered: " + email);
            }
            if (userRepo.existsByGithubUsernameIgnoreCase(github)) {
                throw new DuplicateResourceException("GitHub username already registered: " + github);
            }
            UserAccount saved = userRepo.save(new UserAccount(email, encoder.encode(req.password()), github, UserRole.DEVELOPER));
            SecurityComponents.VexorPrincipal principal = new SecurityComponents.VexorPrincipal(saved);
            return new AuthResponse(jwtService.generate(principal), jwtService.getExpirationMs(),
                    new UserDto(saved.getId(), saved.getEmail(), saved.getGithubUsername(), saved.getRole()));
        }

        @PostMapping("/login")
        public AuthResponse login(@Valid @RequestBody LoginRequest req) {
            Authentication auth = authManager.authenticate(
                    new UsernamePasswordAuthenticationToken(req.email().trim().toLowerCase(), req.password()));
            SecurityComponents.VexorPrincipal p = (SecurityComponents.VexorPrincipal) auth.getPrincipal();
            return new AuthResponse(jwtService.generate(p), jwtService.getExpirationMs(),
                    new UserDto(p.getId(), p.getEmail(), p.getGithubUsername(), p.getRole()));
        }
    }

    @RestController
    @RequestMapping("/api/v1/admin")
    @PreAuthorize("hasRole('ADMIN')")
    public static class AdminController {
        public record CreateRepoRequest(
                @NotBlank @Pattern(regexp = "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$") String repoFullName,
                @NotBlank String webhookSecret,
                @Min(1) @Max(600) Integer rateLimitRpm,
                @Min(0) @Max(100) Integer minPassingScore
        ) {}
        public record RepoView(UUID id, String repoFullName, int rateLimitRpm, int minPassingScore, boolean active) {}
        public record UpsertPatternRequest(
                @NotBlank String cweId,
                @NotBlank String owaspCategory,
                @NotBlank String title,
                @NotBlank String description,
                @NotBlank String remediationGuidance
        ) {}

        private final MonitoredRepoRepository repoRepository;
        private final UserAccountRepository userRepo;
        private final SecurityKnowledgeBaseRepository kbRepository;
        private final RagKnowledgeService ragService;
        private final WebhookSecretCipher cipher;

        public AdminController(
                MonitoredRepoRepository repoRepository,
                UserAccountRepository userRepo,
                SecurityKnowledgeBaseRepository kbRepository,
                RagKnowledgeService ragService,
                WebhookSecretCipher cipher
        ) {
            this.repoRepository = repoRepository;
            this.userRepo = userRepo;
            this.kbRepository = kbRepository;
            this.ragService = ragService;
            this.cipher = cipher;
        }

        @GetMapping("/repositories")
        public java.util.List<RepoView> listRepositories() {
            return repoRepository.findAll().stream()
                    .map(r -> new RepoView(r.getId(), r.getRepoFullName(), r.getRateLimitRpm(), r.getMinPassingScore(), r.isActive()))
                    .toList();
        }

        @PostMapping("/repositories")
        @ResponseStatus(HttpStatus.CREATED)
        public RepoView createRepository(
                @Valid @RequestBody CreateRepoRequest req,
                @AuthenticationPrincipal SecurityComponents.VexorPrincipal principal
        ) {
            if (repoRepository.existsByRepoFullName(req.repoFullName().trim())) {
                throw new DuplicateResourceException("Repository already registered: " + req.repoFullName());
            }
            UserAccount owner = userRepo.findById(principal.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Admin user not found"));
            MonitoredRepo saved = repoRepository.save(new MonitoredRepo(
                    owner,
                    req.repoFullName().trim(),
                    cipher.encrypt(req.webhookSecret()),
                    req.rateLimitRpm() != null ? req.rateLimitRpm() : 12,
                    req.minPassingScore() != null ? req.minPassingScore() : 80
            ));
            return new RepoView(saved.getId(), saved.getRepoFullName(), saved.getRateLimitRpm(), saved.getMinPassingScore(), saved.isActive());
        }

        @GetMapping("/patterns")
        public java.util.List<SecurityKnowledgeEntry> listPatterns() {
            return kbRepository.findAll();
        }

        @PostMapping("/patterns")
        public SecurityKnowledgeEntry upsertPattern(@Valid @RequestBody UpsertPatternRequest req) {
            return ragService.upsertKnowledgeEntry(
                    req.cweId().trim(),
                    req.owaspCategory().trim(),
                    req.title().trim(),
                    req.description().trim(),
                    req.remediationGuidance().trim()
            );
        }
    }

    @RestControllerAdvice
    public static class GlobalProblemAdvice {

        @ExceptionHandler({
                HmacSignatureVerifier.InvalidWebhookSignatureException.class,
                AuthenticationException.class
        })
        public ProblemDetail handleUnauthorized(RuntimeException ex) {
            return problem(HttpStatus.UNAUTHORIZED, "Unauthorized", ex.getMessage());
        }

        @ExceptionHandler({SegregationOfDutiesException.class, AccessDeniedException.class})
        public ProblemDetail handleForbidden(RuntimeException ex) {
            return problem(HttpStatus.FORBIDDEN, "Forbidden", ex.getMessage());
        }

        @ExceptionHandler(ResourceNotFoundException.class)
        public ProblemDetail handleNotFound(ResourceNotFoundException ex) {
            return problem(HttpStatus.NOT_FOUND, "Not Found", ex.getMessage());
        }

        @ExceptionHandler({
                IllegalStageTransitionException.class,
                DuplicateResourceException.class,
                ObjectOptimisticLockingFailureException.class
        })
        public ProblemDetail handleConflict(Exception ex) {
            return problem(HttpStatus.CONFLICT, "Conflict", ex.getMessage());
        }

        @ExceptionHandler(Bucket4jRateLimiter.RateLimitExceededException.class)
        public ResponseEntity<ProblemDetail> handleRateLimit(Bucket4jRateLimiter.RateLimitExceededException ex) {
            ProblemDetail detail = problem(HttpStatus.TOO_MANY_REQUESTS, "Rate Limit Exceeded", ex.getMessage());
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                    .body(detail);
        }

        @ExceptionHandler(IllegalArgumentException.class)
        public ProblemDetail handleBadRequest(IllegalArgumentException ex) {
            return problem(HttpStatus.BAD_REQUEST, "Bad Request", ex.getMessage());
        }

        private static ProblemDetail problem(HttpStatus status, String title, String detail) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
            pd.setTitle(title);
            pd.setType(URI.create("https://vexor.dev/errors/" + status.value()));
            return pd;
        }
    }
}
