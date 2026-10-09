package com.example.Employee.security;

import com.example.Employee.model.User;
import com.example.Employee.repository.UserRepository;
import com.example.Employee.service.JwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtService jwtService;
    private final UserRepository userRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String authHeader = request.getHeader("Authorization");

        // No Authorization header
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7);

        // Bearer token is invalid, expired, or malformed
        // Only populate the SecurityContext if the token IS valid
        if (jwtService.isTokenValid(token)) {

            String username = jwtService.extractUsername(token);

            if (SecurityContextHolder.getContext().getAuthentication() == null) {
                // Check whether the account still exists or maybe could be deleted
                User user = userRepository.findByUsername(username).orElse(null);

                if (user != null) {

                    String role = jwtService.extractRole(token);

                    String authorityName = role.startsWith("ROLE_") ? role : "ROLE_" + role;
                    List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority(authorityName));

                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            username, "", authorities);

                    //this just a container to store authorization and authentication
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            }
        }
        // Only populate the SecurityContext if the token IS valid
        filterChain.doFilter(request, response);
    }
}
