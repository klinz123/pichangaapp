package pe.pichangaapp.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.stereotype.Component;
import pe.pichangaapp.service.AuditoriaService;

@Component
@RequiredArgsConstructor
public class AuditoriaSecurityListener {

    private final AuditoriaService auditoriaService;

    @EventListener
    public void onAuthenticationFailure(AbstractAuthenticationFailureEvent event) {
        String email = event.getAuthentication() != null ? event.getAuthentication().getName() : "Desconocido";
        String motivo = event.getException() != null ? event.getException().getMessage() : "Credenciales inválidas";
        auditoriaService.registrar(
                email,
                null,
                null,
                "FALLO_LOGIN",
                "SEGURIDAD",
                "Intento fallido de autenticación: " + motivo,
                null,
                "DANGER"
        );
    }
}
