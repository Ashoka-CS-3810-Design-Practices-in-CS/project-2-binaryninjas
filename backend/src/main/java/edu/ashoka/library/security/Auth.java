package edu.ashoka.library.security;

import edu.ashoka.library.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;

public final class Auth {
    private Auth() {}
    public static CurrentUser user() {
        var a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !(a.getPrincipal() instanceof CurrentUser u))
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Please sign in again.");
        return u;
    }
    public static long id() { return user().id(); }
}
