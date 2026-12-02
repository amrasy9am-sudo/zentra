package my.zentra.common;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class Current {
    private Current() {
    }

    public static AuthUser user() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.getPrincipal() instanceof AuthUser u) {
            return u;
        }
        throw new ApiException(401, "Sign in to continue.");
    }

    public static AuthUser userOrNull() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return (a != null && a.getPrincipal() instanceof AuthUser u) ? u : null;
    }
}
