package com.vexor.api.config;

import com.vexor.analysis.rag.RagKnowledgeService;
import com.vexor.api.security.WebhookSecretCipher;
import com.vexor.domain.entity.MonitoredRepo;
import com.vexor.domain.entity.UserAccount;
import com.vexor.domain.model.UserRole;
import com.vexor.domain.repository.MonitoredRepoRepository;
import com.vexor.domain.repository.UserAccountRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "vexor.seed-demo-data", havingValue = "true", matchIfMissing = true)
public class BootstrapSeedRunner implements ApplicationRunner {

    private final UserAccountRepository userRepo;
    private final MonitoredRepoRepository repoRepository;
    private final RagKnowledgeService ragKnowledgeService;
    private final PasswordEncoder passwordEncoder;
    private final WebhookSecretCipher secretCipher;

    public BootstrapSeedRunner(
            UserAccountRepository userRepo,
            MonitoredRepoRepository repoRepository,
            RagKnowledgeService ragKnowledgeService,
            PasswordEncoder passwordEncoder,
            WebhookSecretCipher secretCipher
    ) {
        this.userRepo = userRepo;
        this.repoRepository = repoRepository;
        this.ragKnowledgeService = ragKnowledgeService;
        this.passwordEncoder = passwordEncoder;
        this.secretCipher = secretCipher;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepo.count() == 0) {
            userRepo.save(new UserAccount("dev@vexor.dev", passwordEncoder.encode("VexorDev123!"), "alex-dev", UserRole.DEVELOPER));
            userRepo.save(new UserAccount("reviewer@vexor.dev", passwordEncoder.encode("VexorRev123!"), "maya-sec", UserRole.SECURITY_REVIEWER));
            UserAccount admin = userRepo.save(new UserAccount("admin@vexor.dev", passwordEncoder.encode("VexorAdmin123!"), "vexor-admin", UserRole.ADMIN));
            repoRepository.save(new MonitoredRepo(admin, "vexor-org/payment-gateway", secretCipher.encrypt("vexor-l7-secret"), 20, 80));
        }
        ragKnowledgeService.seedDefaultKnowledgeBaseIfEmpty();
    }
}
