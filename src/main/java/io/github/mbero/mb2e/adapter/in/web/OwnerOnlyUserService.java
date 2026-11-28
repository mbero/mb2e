package io.github.mbero.mb2e.adapter.in.web;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

/**
 * Accepts only the configured GitHub login, compared without case, and, when configured, only its numeric account
 * id, which survives a rename of the login. The signed-in user keeps the login and nothing else from the profile.
 */
public class OwnerOnlyUserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    static final String LOGIN = "login";
    static final String ID = "id";

    /** A GitHub account that is not the allowed one; it carries the login for the access-denied page. */
    public static final class LoginRefusal extends OAuth2AuthenticationException {
        private final String login;

        LoginRefusal(String login) {
            super(new OAuth2Error("access_denied", "This GitHub account has no access.", null));
            this.login = login;
        }

        public String login() {
            return login;
        }
    }

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> github;
    private final String allowedLogin;
    private final String allowedId;

    /** {@code allowedId} may be null; then only the login is checked. */
    public OwnerOnlyUserService(OAuth2UserService<OAuth2UserRequest, OAuth2User> github, String allowedLogin,
            String allowedId) {
        this.github = github;
        this.allowedLogin = allowedLogin;
        this.allowedId = allowedId;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) {
        Map<String, Object> profile = github.loadUser(request).getAttributes();
        Object value = profile.get(LOGIN);
        String login = value == null ? "" : value.toString();
        boolean idMatches = allowedId == null || allowedId.equals(String.valueOf(profile.get(ID)));
        if (!login.equalsIgnoreCase(allowedLogin) || !idMatches) {
            throw new LoginRefusal(login);
        }
        return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_OWNER")), Map.of(LOGIN, login), LOGIN);
    }
}
