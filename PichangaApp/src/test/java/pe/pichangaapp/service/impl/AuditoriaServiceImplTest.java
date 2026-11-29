package pe.pichangaapp.service.impl;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import pe.pichangaapp.dao.AuditoriaLogDAO;
import pe.pichangaapp.domain.AuditoriaLog;
import pe.pichangaapp.domain.Rol;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuditoriaServiceImplTest {

    @Mock
    private AuditoriaLogDAO auditoriaLogDAO;

    @InjectMocks
    private AuditoriaServiceImpl auditoriaService;

    private AuditoriaLog logSample;

    @BeforeEach
    void setUp() {
        logSample = new AuditoriaLog();
        logSample.setId(1L);
        logSample.setFechaHora(LocalDateTime.now());
        logSample.setUsuarioEmail("admin@pichangaapp.pe");
        logSample.setUsuarioNombre("Administrador");
        logSample.setRol(Rol.ADMIN);
        logSample.setModulo("SEGURIDAD");
        logSample.setAccion("INICIO_SESION");
        logSample.setDetalle("Inicio de sesión exitoso");
        logSample.setIp("192.168.1.1");
        logSample.setNivel("INFO");
    }

    @Test
    @DisplayName("registrar guarda correctamente un evento de auditoria")
    void registrarEvento() {
        auditoriaService.registrar("user@test.pe", "Test User", Rol.JUGADOR,
                "CANCELAR_RESERVA", "RESERVAS", "Usuario canceló reserva", "10.0.0.1", "WARN");

        ArgumentCaptor<AuditoriaLog> captor = ArgumentCaptor.forClass(AuditoriaLog.class);
        verify(auditoriaLogDAO).save(captor.capture());

        AuditoriaLog guardado = captor.getValue();
        assertThat(guardado.getUsuarioEmail()).isEqualTo("user@test.pe");
        assertThat(guardado.getAccion()).isEqualTo("CANCELAR_RESERVA");
        assertThat(guardado.getModulo()).isEqualTo("RESERVAS");
        assertThat(guardado.getNivel()).isEqualTo("WARN");
        assertThat(guardado.getIp()).isEqualTo("10.0.0.1");
    }

    @Test
    @DisplayName("listar retorna pagina de auditoria usando especificaciones")
    @SuppressWarnings("unchecked")
    void listarAuditoria() {
        Page<AuditoriaLog> page = new PageImpl<>(List.of(logSample));
        when(auditoriaLogDAO.findAll(any(Specification.class), any(PageRequest.class))).thenReturn(page);

        Page<AuditoriaLog> resultado = auditoriaService.listar("SEGURIDAD", "INFO",
                LocalDate.now().minusDays(1), LocalDate.now(), "login", PageRequest.of(0, 10));

        assertThat(resultado.getContent()).hasSize(1);
        assertThat(resultado.getContent().get(0).getAccion()).isEqualTo("INICIO_SESION");
    }

    @Test
    @DisplayName("exportarExcel genera archivo XLSX con los registros filtrados")
    @SuppressWarnings("unchecked")
    void exportarExcelAuditoria() throws Exception {
        when(auditoriaLogDAO.findAll(any(Specification.class), any(org.springframework.data.domain.Sort.class)))
                .thenReturn(List.of(logSample));

        byte[] archivo = auditoriaService.exportarExcel("SEGURIDAD", "INFO", null, null, null);

        assertThat(archivo).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Registro de Auditoría");
            assertThat(wb.getSheetAt(0).getRow(0).getCell(0).getStringCellValue()).isEqualTo("ID");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(6).getStringCellValue()).isEqualTo("INICIO_SESION");
        }
    }
}
