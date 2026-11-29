package pe.pichangaapp.security;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import pe.pichangaapp.domain.Rol;
import pe.pichangaapp.service.AuditoriaService;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class LoginSuccessHandler implements AuthenticationSuccessHandler {

    private final AuditoriaService auditoriaService;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        String destino = "/reservas/mis-reservas";
        if (authentication.getPrincipal() instanceof UsuarioPrincipal principal) {
            String ip = obtenerIp(request);
            auditoriaService.registrar(
                    principal.getUsername(),
                    principal.getNombre(),
                    principal.getRol(),
                    "INICIO_SESION",
                    "SEGURIDAD",
                    "Inicio de sesión exitoso desde " + ip,
                    ip,
                    "INFO"
            );

            if (principal.getRol() == Rol.ADMIN) {
                destino = "/admin";
            } else if (principal.getRol() == Rol.PROPIETARIO) {
                destino = "/panel";
            }
        }
        response.sendRedirect(request.getContextPath() + destino);
    }

    private String obtenerIp(HttpServletRequest request) {
        String xForwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.isNotBlank(xForwarded)) {
            return xForwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
