package com.earhickenbick.saas.persistence.isolation;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class TenantFilterAspect {

    private final TenantHibernateFilterManager filterManager;

    public TenantFilterAspect(TenantHibernateFilterManager filterManager) {
        this.filterManager = filterManager;
    }

    @Before("execution(* com.earhickenbick.saas.persistence.repository..*(..))")
    public void enableTenantFilterBeforeRepositoryCall() {
        filterManager.syncFilterWithContext();
    }
}
