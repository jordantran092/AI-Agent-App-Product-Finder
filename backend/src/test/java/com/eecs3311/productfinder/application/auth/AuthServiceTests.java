package com.eecs3311.productfinder.application.auth;

import com.eecs3311.productfinder.domain.user.User;
import com.eecs3311.productfinder.infrastructure.persistence.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Username and password rules in AuthService, at their exact limits:
 * usernames 3-80 characters of [a-z0-9._-]; passwords at least 12 characters and at most 72 UTF-8 bytes.
 */
class AuthServiceTests {

    private static final String VALID_PASSWORD = "twelve-chars";

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final AuthenticationManager authenticationManager = mock(AuthenticationManager.class);
    private final AuthService service = new AuthService(users, encoder, authenticationManager);

    AuthServiceTests() {
        when(encoder.encode(anyString())).thenReturn("hashed");
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void usernameOf3And80CharactersIsAccepted() {
        assertThat(service.register("abc", VALID_PASSWORD).getUsername()).isEqualTo("abc");
        assertThat(service.register("a".repeat(80), VALID_PASSWORD).getUsername()).hasSize(80);
    }

    @Test
    void usernameOf2Or81CharactersIsRejected() {
        assertBadRequest(() -> service.register("ab", VALID_PASSWORD), "3 to 80");
        assertBadRequest(() -> service.register("a".repeat(81), VALID_PASSWORD), "3 to 80");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void usernameIsTrimmedAndLowercasedButMayNotContainOtherCharacters() {
        assertThat(service.register("  Mixed.Case_User-1  ", VALID_PASSWORD).getUsername())
                .isEqualTo("mixed.case_user-1");
        assertBadRequest(() -> service.register("has space", VALID_PASSWORD), "letters, numbers");
        assertBadRequest(() -> service.register("emoji☺", VALID_PASSWORD), "letters, numbers");
    }

    @Test
    void passwordOf11CharactersIsRejectedAnd12IsAccepted() {
        assertBadRequest(() -> service.register("eleven", "x".repeat(11)), "at least 12");
        assertThat(service.register("twelve", "x".repeat(12))).isNotNull();
    }

    @Test
    void passwordLimitIs72Utf8BytesNotCharacters() {
        String seventyTwoBytes = "é".repeat(36);    // 36 characters, 2 bytes each
        String seventyFourBytes = "é".repeat(37);   // 37 characters, still under 72 characters

        assertThat(service.register("bytes-ok", seventyTwoBytes)).isNotNull();
        assertBadRequest(() -> service.register("bytes-over", seventyFourBytes), "72 UTF-8 bytes");
    }

    @Test
    void duplicateUsernameIsAConflict() {
        when(users.existsByUsernameIgnoreCase("taken")).thenReturn(true);

        assertThatThrownBy(() -> service.register("TAKEN", VALID_PASSWORD))
                .isInstanceOfSatisfying(AuthException.class,
                        exception -> assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void wrongCredentialsBecomeUnauthorizedWithAGenericMessage() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("detail"));

        assertThatThrownBy(() -> service.authenticate("someone", VALID_PASSWORD))
                .isInstanceOfSatisfying(AuthException.class, exception -> {
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(exception.getMessage()).isEqualTo("Invalid username or password");
                });
    }

    private static void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,
                                         String messagePart) {
        assertThatThrownBy(call).isInstanceOfSatisfying(AuthException.class, exception -> {
            assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(exception.getMessage()).contains(messagePart);
        });
    }
}
