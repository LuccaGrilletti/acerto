package br.com.acerto.auth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;

import java.io.IOException;

/**
 * Where a login lands: the page that asked for it, if it is in the user's own area, or the home of
 * the role. The saved page belongs to the browser, not to the user: without the check, an admin
 * logging in where a customer page was open would land on that page, which refuses them.
 */
class LandingPageHandler extends SavedRequestAwareAuthenticationSuccessHandler {

    private final RequestCache savedRequests = new HttpSessionRequestCache();

    LandingPageHandler() {
        setRequestCache(savedRequests);
        setDefaultTargetUrl("/");
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws ServletException, IOException {
        Role role = ((AuthenticatedUser) authentication.getPrincipal()).role();
        if (savedRequests.getRequest(request, response) instanceof DefaultSavedRequest saved
                && !isInAreaOf(role, saved.getRequestURI().substring(saved.getContextPath().length()))) {
            savedRequests.removeRequest(request, response);
        }
        super.onAuthenticationSuccess(request, response, authentication);
    }

    private static boolean isInAreaOf(Role role, String path) {
        String area = switch (role) {
            case ADMIN -> "/admin";
            case CLIENT -> "/client";
        };
        return path.equals(area) || path.startsWith(area + "/");
    }
}
