package ai.docuvault.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-that-is-at-least-32-bytes!!";

    private final JwtService jwtService = new JwtService(SECRET, 60_000);

    @Test
    void generatedTokenRoundTripsSubject() {
        String token = jwtService.generateToken("alice@example.com");

        assertThat(jwtService.extractSubject(token)).contains("alice@example.com");
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService shortLived = new JwtService(SECRET, -1_000);
        String token = shortLived.generateToken("bob@example.com");

        assertThat(shortLived.extractSubject(token)).isEmpty();
    }

    @Test
    void tamperedTokenIsRejected() {
        String token = jwtService.generateToken("carol@example.com");
        String tampered = token.substring(0, token.length() - 4) + "AAAA";

        assertThat(jwtService.extractSubject(tampered)).isEmpty();
    }

    @Test
    void tokenSignedWithDifferentKeyIsRejected() {
        JwtService other = new JwtService("another-secret-key-that-is-32-bytes-long!!!", 60_000);
        String token = other.generateToken("dave@example.com");

        assertThat(jwtService.extractSubject(token)).isEmpty();
    }
}
