package pe.pichangaapp.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import pe.pichangaapp.domain.AuditoriaLog;
import pe.pichangaapp.domain.Rol;

import java.time.LocalDate;
import java.util.List;

public interface AuditoriaService {

    void registrar(String usuarioEmail, String usuarioNombre, Rol rol, String accion, String modulo, String detalle, String ip, String nivel);

    void registrar(String accion, String modulo, String detalle, String nivel);

    Page<AuditoriaLog> listar(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q, Pageable pageable);

    List<AuditoriaLog> listarTodosFiltrados(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q);

    byte[] exportarExcel(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q);
}
