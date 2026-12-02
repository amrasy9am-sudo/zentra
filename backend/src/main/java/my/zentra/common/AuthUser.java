package my.zentra.common;

/** The signed-in user, taken from the JWT. companyId is the tenant for every query. */
public record AuthUser(Long userId, Long companyId, Long employeeId, String role, String name, boolean demo) {
    public boolean isHr() {
        return "HR_ADMIN".equals(role);
    }

    public boolean isManager() {
        return "MANAGER".equals(role);
    }
}
