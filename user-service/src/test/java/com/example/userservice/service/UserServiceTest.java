package com.example.userservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.userservice.dto.ChangePasswordRequest;
import com.example.userservice.dto.UpdateProfileRequest;
import com.example.userservice.dto.UserResponse;
import com.example.userservice.entity.Role;
import com.example.userservice.entity.User;
import com.example.userservice.enums.RoleName;
import com.example.userservice.exception.BadRequestException;
import com.example.userservice.exception.ResourceNotFoundException;
import com.example.userservice.repository.RefreshTokenRepository;
import com.example.userservice.repository.RoleRepository;
import com.example.userservice.repository.UserRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void getProfileByEmail_returnsUserResponse() {
        User user = new User();
        user.setId(1L);
        user.setFullName("Sara Ahmed");
        user.setEmail("sara@example.com");
        user.setRoles(Set.of(new Role(RoleName.USER)));

        when(userRepository.findByEmail("sara@example.com")).thenReturn(Optional.of(user));

        UserResponse response = userService.getProfileByEmail("sara@example.com");

        assertEquals("Sara Ahmed", response.fullName());
        assertEquals("sara@example.com", response.email());
    }

    @Test
    void updateProfile_updatesFields() {
        User user = new User();
        user.setId(1L);
        user.setFullName("Old Name");
        user.setEmail("sara@example.com");
        user.setRoles(Set.of(new Role(RoleName.USER)));

        when(userRepository.findByEmail("sara@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponse updated = userService.updateProfile(
                "sara@example.com",
                new UpdateProfileRequest("Sara Khan", "03009998877", "Karachi")
        );

        assertEquals("Sara Khan", updated.fullName());
        assertEquals("03009998877", updated.phone());
        assertEquals("Karachi", updated.address());
    }

    @Test
    void changePassword_throwsWhenCurrentPasswordDoesNotMatch() {
        User user = new User();
        user.setEmail("sara@example.com");
        user.setPassword("hashed-old");

        when(userRepository.findByEmail("sara@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "hashed-old")).thenReturn(false);

        assertThrows(
                BadRequestException.class,
                () -> userService.changePassword("sara@example.com", new ChangePasswordRequest("wrong", "newpass123"))
        );
    }

    @Test
    void changePassword_updatesPasswordAndRevokesRefreshTokens() {
        User user = new User();
        user.setEmail("sara@example.com");
        user.setPassword("hashed-old");

        when(userRepository.findByEmail("sara@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("oldpass", "hashed-old")).thenReturn(true);
        when(passwordEncoder.matches("newpass123", "hashed-old")).thenReturn(false);
        when(passwordEncoder.encode("newpass123")).thenReturn("hashed-new");

        userService.changePassword("sara@example.com", new ChangePasswordRequest("oldpass", "newpass123"));

        assertEquals("hashed-new", user.getPassword());
        verify(userRepository).save(user);
        verify(refreshTokenRepository).deleteByUser(user);
    }

    @Test
    void getUserById_throwsWhenNotFound() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> userService.getUserById(99L));
    }

    @Test
    void getAllUsers_throwsOnInvalidPagination() {
        assertThrows(BadRequestException.class, () -> userService.getAllUsers(-1, 10, "id", "asc"));
        assertThrows(BadRequestException.class, () -> userService.getAllUsers(0, 0, "id", "asc"));
    }
}
