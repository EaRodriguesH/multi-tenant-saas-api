package com.earhickenbick.saas.core.plan;

public enum PlanTier {
    FREE(3, 3, 60),
    PRO(25, 20, 300),
    ENTERPRISE(500, 200, 1200);

    private final int maxProjects;
    private final int maxMembers;
    private final int requestsPerMinute;

    PlanTier(int maxProjects, int maxMembers, int requestsPerMinute) {
        this.maxProjects = maxProjects;
        this.maxMembers = maxMembers;
        this.requestsPerMinute = requestsPerMinute;
    }

    public int maxProjects() {
        return maxProjects;
    }

    public int maxMembers() {
        return maxMembers;
    }

    public int requestsPerMinute() {
        return requestsPerMinute;
    }
}
