package com.example.Employee.controller;

import com.example.Employee.dto.LoginRequest;
import com.example.Employee.service.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/login")
public class AuthController {

    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    @PostMapping
    public String login(@RequestBody LoginRequest request){
       Authentication authentication=  authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(
                request.getUsername(),
                request.getPassword()
        ));
       String role = authentication.getAuthorities()
               .iterator()
               .next()
               .getAuthority()
               .replace("ROLE_", "");
       return jwtService.generateToken(authentication.getName(), role);

    }

}
