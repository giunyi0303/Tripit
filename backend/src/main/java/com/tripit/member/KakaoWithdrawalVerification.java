package com.tripit.member;

import java.time.Instant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Short-lived proof is kept server-side and is bound to the original session and OAuth state. */
@Component
public class KakaoWithdrawalVerification {
    private static final String INTENT = KakaoWithdrawalVerification.class.getName() + ".intent";
    private static final String PROOF = KakaoWithdrawalVerification.class.getName() + ".proof";
    private record Intent(String loginId, Instant expires, String state) implements java.io.Serializable {}
    public record Proof(String loginId, String kakaoId, String token, Instant expires) implements java.io.Serializable {
        @Override public String toString() { return "KakaoWithdrawalProof[redacted]"; }
    }
    public void begin(HttpSession session, String loginId) {
        clear(session);
        session.setAttribute(INTENT, new Intent(loginId, Instant.now().plusSeconds(300), null));
    }
    public boolean pending(HttpSession session) { return session != null && session.getAttribute(INTENT) != null; }
    public void bind(HttpServletRequest request, String state) {
        HttpSession session = request.getSession(false);
        if (!pending(session)) return;
        Intent intent = (Intent) session.getAttribute(INTENT);
        require(intent.expires().isAfter(Instant.now()));
        session.setAttribute(INTENT, new Intent(intent.loginId(), intent.expires(), state));
    }
    public String expectedLogin() {
        HttpServletRequest request = currentRequest();
        HttpSession session = request.getSession(false);
        if (!pending(session)) return null;
        Intent intent = (Intent) session.getAttribute(INTENT);
        require(intent.expires().isAfter(Instant.now()) && intent.state() != null
                && intent.state().equals(request.getParameter("state")));
        return intent.loginId();
    }
    public void verified(String loginId, String kakaoId, String token, Instant tokenExpiry) {
        HttpSession session = currentRequest().getSession(false);
        require(loginId.equals(expectedLogin()));
        Instant expires = Instant.now().plusSeconds(300);
        if (tokenExpiry != null && tokenExpiry.isBefore(expires)) expires = tokenExpiry;
        session.setAttribute(PROOF, new Proof(loginId, kakaoId, token, expires));
    }
    public boolean finish(HttpSession session, String loginId) {
        if (!pending(session)) return false;
        require(proof(session, loginId) != null);
        session.removeAttribute(INTENT);
        return true;
    }
    public Proof proof(HttpSession session, String loginId) {
        if (session == null || !(session.getAttribute(PROOF) instanceof Proof proof)) return null;
        if (!proof.loginId().equals(loginId) || !proof.expires().isAfter(Instant.now())) {
            session.removeAttribute(PROOF);
            return null;
        }
        return proof;
    }
    public void clear(HttpSession session) {
        if (session != null) { session.removeAttribute(INTENT); session.removeAttribute(PROOF); }
    }
    private HttpServletRequest currentRequest() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
    }
    private void require(boolean valid) {
        if (!valid) throw new OAuth2AuthenticationException(new OAuth2Error("withdrawal_verification_failed"));
    }
}
