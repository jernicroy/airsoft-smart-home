package com.irrigation.platform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.irrigation.platform.common.ApiErrorResponse;
import com.irrigation.platform.common.TokenUtils;
import com.irrigation.platform.device.DeviceEntity;
import com.irrigation.platform.device.DeviceRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

public class DeviceAuthFilter extends OncePerRequestFilter {

    public static final String DEVICE_TOKEN_HEADER = "X-Device-Token";

    private final DeviceRepository deviceRepository;
    private final ObjectMapper objectMapper;

    public DeviceAuthFilter(DeviceRepository deviceRepository, ObjectMapper objectMapper) {
        this.deviceRepository = deviceRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String rawToken = request.getHeader(DEVICE_TOKEN_HEADER);
        if (rawToken == null || rawToken.isBlank()) {
            writeUnauthorized(response, "Missing X-Device-Token header");
            return;
        }

        String tokenHash = TokenUtils.sha256Hex(rawToken.trim());
        Optional<DeviceEntity> deviceOpt = deviceRepository.findByTokenHash(tokenHash);
        if (deviceOpt.isEmpty()) {
            writeUnauthorized(response, "Invalid device token");
            return;
        }

        DeviceEntity device = deviceOpt.get();
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                device.getDeviceId(),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_DEVICE"))
        );
        SecurityContextHolder.getContext().setAuthentication(auth);
        filterChain.doFilter(request, response);
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ApiErrorResponse.of(message));
    }
}
