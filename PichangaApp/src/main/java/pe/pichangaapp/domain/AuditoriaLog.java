package pe.pichangaapp.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "auditoria_log")
@Getter
@Setter
@NoArgsConstructor
public class AuditoriaLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fecha_hora", nullable = false)
    private LocalDateTime fechaHora;

    @Column(name = "usuario_email", length = 150)
    private String usuarioEmail;

    @Column(name = "usuario_nombre", length = 150)
    private String usuarioNombre;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private Rol rol;

    @Column(nullable = false, length = 50)
    private String accion;

    @Column(nullable = false, length = 30)
    private String modulo;

    @Column(nullable = false, length = 500)
    private String detalle;

    @Column(length = 45)
    private String ip;

    @Column(nullable = false, length = 10)
    private String nivel; // INFO, WARN, DANGER

    @PrePersist
    void antesDeGuardar() {
        if (fechaHora == null) {
            fechaHora = LocalDateTime.now();
        }
        if (nivel == null) {
            nivel = "INFO";
        }
    }
}
