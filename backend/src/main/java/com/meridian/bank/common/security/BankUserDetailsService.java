package com.meridian.bank.common.security;

import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BankUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public BankUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String publicId) throws UsernameNotFoundException {
        User user = userRepository.findByPublicIdAndDeletedFalse(publicId)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
        return new BankUserPrincipal(user);
    }
}
