package pet.project.auth.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import pet.project.auth.domain.User;
import pet.project.auth.repository.UserRepository;
import pet.project.auth.dto.UserCreateDto;
import pet.project.auth.exception.UserNotFoundException;
import pet.project.auth.exception.UserRefreshRatingFailedException;
import pet.project.auth.exception.UserUpdatePasswordException;
import pet.project.auth.mapper.UserCreateMapper;

import java.util.Collections;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {
    private final UserRepository userRepository;
    private final UserCreateMapper userCreateMapper;
    private final PasswordEncoder passwordEncoder;

    public User save(UserCreateDto userCreateDto) {
        User user = userCreateMapper.mapFrom(userCreateDto);

        return userRepository.save(user);
    }

    public User findById(Long id){
        return userRepository.findById(id).orElseThrow(() -> new UserNotFoundException(id));
    }

    public User findByUsername(String username){
        return userRepository.findUserByUsername(username).orElseThrow(() -> new UserNotFoundException(username));
    }

    public boolean usernameExists(String username) {
        return userRepository.existsByUsername(username);
    }

    public boolean emailExists(String email) {
        return userRepository.existsByEmail(email);
    }

    public void updateUserPassword(String username, String newPassword) {

        newPassword = passwordEncoder.encode(newPassword);

        try{
            int updated = userRepository.updateUserPassword(username, newPassword);
            if (updated != 1) {
                throw new IllegalStateException("Expected to update one user, updated: " + updated);
            }
        }catch (RuntimeException e){
            log.error("Password update failed for user: {}", username, e);

            throw new UserUpdatePasswordException();
        }
    }

    @Scheduled(cron = "0 0 0 * * *")
    public void refreshAllUserRatings(){
        try{
            userRepository.refreshAllUserRatings();
        }catch (Exception e){
            log.error("User refresh failed: {}",e.getMessage());

            throw new UserRefreshRatingFailedException();
        }
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return userRepository.findUserByUsername(username)
                .map(user -> new org.springframework.security.core.userdetails.User(
                        user.getUsername(),
                        user.getPassword(),
                        Collections.singleton(new SimpleGrantedAuthority("ROLE_" + user.getRole()))
                ))
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
    }
}
