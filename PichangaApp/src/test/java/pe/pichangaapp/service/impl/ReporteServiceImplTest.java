package pe.pichangaapp.service.impl;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pe.pichangaapp.dao.*;
import pe.pichangaapp.domain.*;
import pe.pichangaapp.service.DisponibilidadService;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReporteServiceImplTest {

    @Mock
    private CanchaDAO canchaDAO;
    @Mock
    private ReservaDAO reservaDAO;
    @Mock
    private PagoDAO pagoDAO;
    @Mock
    private PichangaDAO pichangaDAO;
    @Mock
    private CalificacionDAO calificacionDAO;
    @Mock
    private UsuarioDAO usuarioDAO;
    @Mock
    private HorarioDAO horarioDAO;
    @Mock
    private DisponibilidadService disponibilidadService;

    @InjectMocks
    private ReporteServiceImpl reporteService;

    private Usuario propietario;
    private Usuario jugador;
    private Cancha cancha;
    private Reserva reserva;
    private Pago pago;

    @BeforeEach
    void setUp() {
        propietario = new Usuario();
        propietario.setId(10L);
        propietario.setNombre("Juan Pérez");
        propietario.setEmail("juan@pichangaapp.pe");
        propietario.setRol(Rol.PROPIETARIO);
        propietario.setTelefono("999888777");
        propietario.setActivo(true);
        propietario.setFechaRegistro(LocalDateTime.now());

        jugador = new Usuario();
        jugador.setId(20L);
        jugador.setNombre("Carlos Gol");
        jugador.setEmail("carlos@pichangaapp.pe");
        jugador.setRol(Rol.JUGADOR);
        jugador.setTelefono("911222333");
        jugador.setActivo(true);
        jugador.setFechaRegistro(LocalDateTime.now());

        cancha = new Cancha();
        cancha.setId(1L);
        cancha.setNombre("Cancha Maracaná");
        cancha.setPropietario(propietario);
        cancha.setDistrito("San Borja");
        cancha.setDireccion("Av. Aviación 123");
        cancha.setSuperficie(TipoSuperficie.CESPED_SINTETICO);
        cancha.setCapacidad(10);
        cancha.setPrecioHora(BigDecimal.valueOf(100));
        cancha.setHoraApertura(LocalTime.of(8, 0));
        cancha.setHoraCierre(LocalTime.of(23, 0));
        cancha.setActiva(true);

        reserva = new Reserva();
        reserva.setId(100L);
        reserva.setCodigo("PIC-ABC12");
        reserva.setCancha(cancha);
        reserva.setUsuario(jugador);
        reserva.setFecha(LocalDate.now());
        reserva.setHoraInicio(LocalTime.of(19, 0));
        reserva.setHoraFin(LocalTime.of(20, 0));
        reserva.setEstado(EstadoReserva.CONFIRMADA);
        reserva.setPrecioTotal(BigDecimal.valueOf(100));

        pago = new Pago();
        pago.setId(500L);
        pago.setReserva(reserva);
        pago.setMetodo(MetodoPago.YAPE);
        pago.setMonto(BigDecimal.valueOf(100));
        pago.setMontoReembolsado(BigDecimal.ZERO);
        pago.setEstado(EstadoPago.PAGADO);
        pago.setTransaccionId("TX-12345678");
    }

    @Test
    @DisplayName("exportarExcel genera reporte XLSX con resumen y reservas para el propietario")
    void exportarExcelPropietario() throws Exception {
        LocalDate hoy = LocalDate.now();
        when(usuarioDAO.findById(10L)).thenReturn(Optional.of(propietario));
        when(reservaDAO.listarDelPropietarioEnRango(eq(10L), any(), any(), anyList())).thenReturn(List.of(reserva));
        when(pagoDAO.findByReservaCanchaPropietarioId(10L)).thenReturn(List.of(pago));
        when(canchaDAO.findByPropietarioIdOrderByNombreAsc(10L)).thenReturn(List.of(cancha));
        when(horarioDAO.findByCanchaIdOrderByDiaSemanaAsc(1L)).thenReturn(List.of());

        byte[] archivo = reporteService.exportarExcel(10L, hoy.minusDays(7), hoy);

        assertThat(archivo).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(2);
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Resumen Ejecutivo");
            assertThat(wb.getSheetAt(1).getSheetName()).isEqualTo("Detalle de Reservas");
            assertThat(wb.getSheetAt(1).getRow(0).getCell(0).getStringCellValue()).isEqualTo("Código");
            assertThat(wb.getSheetAt(1).getRow(1).getCell(0).getStringCellValue()).isEqualTo("PIC-ABC12");
        }
    }

    @Test
    @DisplayName("exportarExcelAdmin genera libro con 4 hojas completas para el administrador")
    void exportarExcelAdmin() throws Exception {
        LocalDate hoy = LocalDate.now();
        when(reservaDAO.listarEnRango(any(), any(), anyList())).thenReturn(List.of(reserva));
        when(pagoDAO.findAll()).thenReturn(List.of(pago));
        when(canchaDAO.findAllByOrderByNombreAsc()).thenReturn(List.of(cancha));
        when(usuarioDAO.findAllByOrderByFechaRegistroDesc()).thenReturn(List.of(propietario, jugador));

        byte[] archivo = reporteService.exportarExcelAdmin(hoy.minusDays(15), hoy);

        assertThat(archivo).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(4);
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Auditoría de Reservas");
            assertThat(wb.getSheetAt(1).getSheetName()).isEqualTo("Directorio de Canchas");
            assertThat(wb.getSheetAt(2).getSheetName()).isEqualTo("Directorio de Usuarios");
            assertThat(wb.getSheetAt(3).getSheetName()).isEqualTo("Resumen Ejecutivo");
        }
    }

    @Test
    @DisplayName("exportarUsuariosExcel genera libro con directorio de usuarios")
    void exportarUsuariosExcel() throws Exception {
        when(usuarioDAO.findAllByOrderByFechaRegistroDesc()).thenReturn(List.of(propietario, jugador));

        byte[] archivo = reporteService.exportarUsuariosExcel();

        assertThat(archivo).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Directorio de Usuarios");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(1).getStringCellValue()).isEqualTo("Juan Pérez");
        }
    }

    @Test
    @DisplayName("exportarCanchasExcel genera libro con directorio de canchas")
    void exportarCanchasExcel() throws Exception {
        when(canchaDAO.findAllByOrderByNombreAsc()).thenReturn(List.of(cancha));

        byte[] archivo = reporteService.exportarCanchasExcel();

        assertThat(archivo).isNotEmpty();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetAt(0).getSheetName()).isEqualTo("Directorio de Canchas");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(1).getStringCellValue()).isEqualTo("Cancha Maracaná");
        }
    }
}
