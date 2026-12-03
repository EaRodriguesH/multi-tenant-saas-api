package com.earhickenbick.saas.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.earhickenbick.saas.core.context.TenantContext;
import com.earhickenbick.saas.core.exception.SaasExceptions.TenantIsolationViolationException;
import com.earhickenbick.saas.core.plan.PlanTier;
import com.earhickenbick.saas.core.security.TenantPrincipal;
import com.earhickenbick.saas.core.security.TenantRole;
import com.earhickenbick.saas.persistence.entity.AuditLogEntity;
import com.earhickenbick.saas.persistence.entity.ProjectEntity;
import com.earhickenbick.saas.persistence.entity.TenantEntity;
import com.earhickenbick.saas.persistence.isolation.TenantHibernateFilterManager;
import com.earhickenbick.saas.persistence.isolation.TenantSpecifications;
import com.earhickenbick.saas.persistence.repository.AuditLogRepository;
import com.earhickenbick.saas.persistence.repository.ProjectRepository;
import com.earhickenbick.saas.persistence.repository.TenantRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class TenantPersistenceIsolationTest {

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private TenantHibernateFilterManager filterManager;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate tx;

    @Test
    void shouldIsolateQueriesUsingHibernateFilterAndSpecifications() {
        Instant now = Instant.now();
        TenantEntity t1 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "iso-a-" + UUID.randomUUID().toString().substring(0, 8), "Tenant A", PlanTier.PRO, now));
        TenantEntity t2 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "iso-b-" + UUID.randomUUID().toString().substring(0, 8), "Tenant B", PlanTier.PRO, now));

        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), t1.getId(), t1.getSlug(), "a@t1.test", TenantRole.OWNER);
        TenantPrincipal p2 = new TenantPrincipal(UUID.randomUUID(), t2.getId(), t2.getSlug(), "b@t2.test", TenantRole.OWNER);

        ProjectEntity proj1;
        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            proj1 = projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t1.getId(), "ALPHA", "Alpha", "desc", p1.userId(), now));
        }
        ProjectEntity proj2;
        try (TenantContext.Scope ignored = TenantContext.open(p2)) {
            proj2 = projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t2.getId(), "BETA", "Beta", "desc", p2.userId(), now));
        }

        // Under Tenant A context, Hibernate filter restricts even findAll() to Tenant A only
        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            List<ProjectEntity> viaFilter = tx.execute(status -> {
                filterManager.syncFilterWithContext();
                return projectRepository.findAll();
            });
            assertThat(viaFilter).extracting(ProjectEntity::getId).containsExactly(proj1.getId());
            assertThat(projectRepository.findByIdAndTenantIdAndDeletedAtIsNull(proj2.getId(), t1.getId())).isEmpty();
            assertThat(projectRepository.findAll(TenantSpecifications.projectsForTenant(t1.getId(), false, null)))
                    .extracting(ProjectEntity::getId)
                    .containsExactly(proj1.getId());
        }
    }

    @Test
    void shouldBlockCrossTenantWriteAtPrePersist() {
        Instant now = Instant.now();
        TenantEntity t1 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "wrt-a-" + UUID.randomUUID().toString().substring(0, 8), "Write A", PlanTier.FREE, now));
        TenantEntity t2 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "wrt-b-" + UUID.randomUUID().toString().substring(0, 8), "Write B", PlanTier.FREE, now));
        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), t1.getId(), t1.getSlug(), "a@t1.test", TenantRole.OWNER);

        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            ProjectEntity forged = new ProjectEntity(UUID.randomUUID(), t2.getId(), "FORGED", "Forged", "desc", p1.userId(), now);
            assertThatThrownBy(() -> projectRepository.saveAndFlush(forged))
                    .isInstanceOf(TenantIsolationViolationException.class)
                    .hasMessageContaining("Cross-tenant write blocked");
        }
    }

    @Test
    void shouldAllowReusingProjectCodeAfterSoftDelete() {
        Instant now = Instant.now();
        TenantEntity t1 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "sd-" + UUID.randomUUID().toString().substring(0, 8), "SoftDel", PlanTier.PRO, now));
        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), t1.getId(), t1.getSlug(), "a@sd.test", TenantRole.OWNER);

        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            ProjectEntity first = projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t1.getId(), "CRM", "CRM v1", "desc", p1.userId(), now));
            first.softDelete(now.plusSeconds(10));
            projectRepository.saveAndFlush(first);

            ProjectEntity second = projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t1.getId(), "CRM", "CRM v2", "desc", p1.userId(), now.plusSeconds(20)));
            assertThat(second.getId()).isNotEqualTo(first.getId());
            assertThat(projectRepository.findAll(TenantSpecifications.projectsForTenant(t1.getId(), false, null)))
                    .extracting(ProjectEntity::getName)
                    .containsExactly("CRM v2");
            assertThat(projectRepository.findAll(TenantSpecifications.projectsForTenant(t1.getId(), true, null)))
                    .hasSize(2);
        }
    }

    @Test
    void shouldRejectMutatingOrRemovingAuditLogs() {
        Instant now = Instant.now();
        TenantEntity t1 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "aud-" + UUID.randomUUID().toString().substring(0, 8), "Audit", PlanTier.FREE, now));
        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), t1.getId(), t1.getSlug(), "a@aud.test", TenantRole.OWNER);

        AuditLogEntity saved;
        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            saved = auditLogRepository.saveAndFlush(new AuditLogEntity(
                    UUID.randomUUID(), t1.getId(), p1.userId(), p1.email(),
                    "PROJECT_CREATED", "PROJECT", UUID.randomUUID().toString(), "{}", now));
        }

        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            AuditLogEntity managed = entityManager.find(AuditLogEntity.class, saved.getId());
            entityManager.remove(managed);
            entityManager.flush();
        })).isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    void shouldEscapeLikeWildcardsInProjectSearch() {
        Instant now = Instant.now();
        TenantEntity t1 = tenantRepository.saveAndFlush(new TenantEntity(UUID.randomUUID(), "lk-" + UUID.randomUUID().toString().substring(0, 8), "Like", PlanTier.PRO, now));
        TenantPrincipal p1 = new TenantPrincipal(UUID.randomUUID(), t1.getId(), t1.getSlug(), "a@lk.test", TenantRole.OWNER);

        try (TenantContext.Scope ignored = TenantContext.open(p1)) {
            projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t1.getId(), "P1", "100% Real", "desc", p1.userId(), now));
            projectRepository.saveAndFlush(new ProjectEntity(UUID.randomUUID(), t1.getId(), "P2", "1000 Fake", "desc", p1.userId(), now));

            List<ProjectEntity> found = projectRepository.findAll(TenantSpecifications.projectsForTenant(t1.getId(), false, "100%"));
            assertThat(found).extracting(ProjectEntity::getCode).containsExactly("P1");
        }
    }
}
