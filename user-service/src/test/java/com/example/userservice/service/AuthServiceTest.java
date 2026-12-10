package com.example.userservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.userservice.dto.AuthResponse;
import com.example.userservice.dto.LoginRequest;
import com.example.userservice.dto.RefreshTokenRequest;
import com.example.userservice.dto.RegisterRequest;
import com.example.userservice.entity.RefreshToken;
import com.example.userservice.entity.Role;
import com.example.userservice.entity.User;
import com.example.userservice.enums.RoleName;
import com.example.userservice.exception.DuplicateResourceException;
import com.example.userservice.repository.RoleRepository;
import com.example.userservice.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @InjectMocks
    private AuthService authService;

    @Test
    void register_createsUserAndReturnsTokens() {
        RegisterRequest request = new RegisterRequest("Ali Khan", "Ali@Example.com", "secret123", "03001234567", "Lahore");
        Role userRole = new Role(RoleName.USER);

        User savedUser = new User();
        savedUser.setId(1L);
        savedUser.setFullName("Ali Khan");
        savedUser.setEmail("ali@example.com");
        savedUser.setPassword("encoded");
        savedUser.setRoles(Set.of(userRole));

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setToken("refresh-123");
        refreshToken.setUser(savedUser);
        refreshToken.setExpiryDate(Instant.now().plusSeconds(3600));

        when(userRepository.existsByEmail("ali@example.com")).thenReturn(false);
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));
        when(passwordEncoder.encode("secret123")).thenReturn("encoded");
        when(userRepository.save(any(User.class))).thenReturn(savedUser);
        when(refreshTokenService.createRefreshToken(savedUser)).thenReturn(refreshToken);
        when(jwtService.generateAccessToken(any(UserDetails.class))).thenReturn("access-jwt");
        when(jwtService.getAccessTokenExpirationMs()).thenReturn(900000L);

        AuthResponse response = authService.register(request);

        assertNotNull(response);
        assertEquals("access-jwt", response.accessToken());
        assertEquals("refresh-123", response.refreshToken());
        assertEquals("Bearer", response.tokenType());
        assertEquals("ali@example.com", response.user().email());
    }

    @Test
    void register_throwsWhenEmailAlreadyExists() {
        RegisterRequest request = new RegisterRequest("Ali Khan", "ali@example.com", "secret123", null, null);
        when(userRepository.existsByEmail("ali@example.com")).thenReturn(true);

        assertThrows(DuplicateResourceException.class, () -> authService.register(request));
    }

    @Test
    void login_authenticatesAndReturnsTokens() {
        LoginRequest request = new LoginRequest("ali@example.com", "secret123");
        User user = new User();
        user.setId(1L);
        user.setFullName("Ali Khan");
        user.setEmail("ali@example.com");
        user.setPassword("encoded");
        user.setRoles(Set.of(new Role(RoleName.USER)));

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setToken("refresh-456");
        refreshToken.setUser(user);

        when(userRepository.findByEmail("ali@example.com")).thenReturn(Optional.of(user));
        when(refreshTokenService.createRefreshToken(user)).thenReturn(refreshToken);
        when(jwtService.generateAccessToken(any(UserDetails.class))).thenReturn("access-jwt-2");
        when(jwtService.getAccessTokenExpirationMs()).thenReturn(900000L);

        AuthResponse response = authService.login(request);

        verify(authenticationManager).authenticate(new UsernamePasswordAuthenticationToken("ali@example.com", "secret123"));
        assertEquals("access-jwt-2", response.accessToken());
        assertEquals("refresh-456", response.refreshToken());
    }

    @Test
    void refreshToken_rotatesTokenAndReturnsNewAccessToken() {
        User user = new User();
        user.setId(1L);
        user.setFullName("Ali Khan");
        user.setEmail("ali@example.com");
        user.setPassword("encoded");
        user.setRoles(Set.of(new Role(RoleName.USER)));

        RefreshToken oldToken = new RefreshToken();
        oldToken.setToken("old-refresh");
        oldToken.setUser(user);

        RefreshToken newToken = new RefreshToken();
        newToken.setToken("new-refresh");
        newToken.setUser(user);

        when(refreshTokenService.verifyRefreshToken("old-refresh")).thenReturn(oldToken);
        when(refreshTokenService.rotateRefreshToken(oldToken)).thenReturn(newToken);
        when(jwtService.generateAccessToken(any(UserDetails.class))).thenReturn("new-access-jwt");
        when(jwtService.getAccessTokenExpirationMs()).thenReturn(900000L);

        AuthResponse response = authService.refreshToken(new RefreshTokenRequest("old-refresh"));

        assertEquals("new-access-jwt", response.accessToken());
        assertEquals("new-refresh", response.refreshToken());
    }
}
