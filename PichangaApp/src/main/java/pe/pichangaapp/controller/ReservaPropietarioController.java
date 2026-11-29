package pe.pichangaapp.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import pe.pichangaapp.security.UsuarioPrincipal;
import pe.pichangaapp.service.CanchaService;
import pe.pichangaapp.service.ReporteService;
import pe.pichangaapp.service.ReservaService;

import java.time.LocalDate;
import java.util.List;

/**
 * Reservas del propietario.
 * - GET /panel/reservas → listado de reservas de las canchas del propietario.
 * - GET /panel/reservas/exportar-excel → exportar reporte de reservas a Excel.
 * - GET /panel/reservas/exportar-csv → exportar reservas a CSV.
 * - POST /panel/reservas/{id}/cancelar → cancelar reserva por el propietario.
 */
@Controller
@RequiredArgsConstructor
@RequestMapping("/panel/reservas")
public class ReservaPropietarioController {

    private final ReservaService reservaService;
    private final CanchaService canchaService;
    private final ReporteService reporteService;
    private final pe.pichangaapp.service.AuditoriaService auditoriaService;

    @GetMapping
    public String reservas(@AuthenticationPrincipal UsuarioPrincipal principal,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                           Model model) {
        Long propietarioId = principal.getId();
        LocalDate desdeEfectiva = (desde != null) ? desde : LocalDate.now().minusDays(30);
        LocalDate hastaEfectiva = (hasta != null) ? hasta : LocalDate.now().plusDays(30);

        var reservas = reservaService.delPropietario(propietarioId, desdeEfectiva, hastaEfectiva);
        model.addAttribute("reservas", reservas);
        model.addAttribute("desde", desdeEfectiva);
        model.addAttribute("hasta", hastaEfectiva);
        return "panel/reservas";
    }

    @GetMapping("/exportar-excel")
    public ResponseEntity<byte[]> exportarExcel(
            @AuthenticationPrincipal UsuarioPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        LocalDate desdeEfectiva = (desde != null) ? desde : LocalDate.now().minusDays(30);
        LocalDate hastaEfectiva = (hasta != null) ? hasta : LocalDate.now().plusDays(30);
        byte[] bytes = reporteService.exportarExcel(principal.getId(), desdeEfectiva, hastaEfectiva);
        String filename = "reservas_propietario_" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(bytes);
    }

    @GetMapping("/exportar-csv")
    public ResponseEntity<byte[]> exportarCsv(
            @AuthenticationPrincipal UsuarioPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        LocalDate desdeEfectiva = (desde != null) ? desde : LocalDate.now().minusDays(30);
        LocalDate hastaEfectiva = (hasta != null) ? hasta : LocalDate.now().plusDays(30);
        byte[] bytes = reporteService.exportarCsv(principal.getId(), desdeEfectiva, hastaEfectiva);
        String filename = "reservas_propietario_" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(bytes);
    }

    @PostMapping("/{id}/cancelar")
    public String cancelar(@PathVariable Long id,
                           @AuthenticationPrincipal UsuarioPrincipal principal,
                           RedirectAttributes redirectAttributes) {
        try {
            reservaService.cancelarPorPropietario(id, principal.getId());
            auditoriaService.registrar(
                    principal.getUsername(),
                    principal.getNombre(),
                    principal.getRol(),
                    "CANCELAR_RESERVA",
                    "RESERVAS",
                    "Propietario canceló reserva ID " + id,
                    null,
                    "WARN"
            );
            redirectAttributes.addFlashAttribute("mensajeExito", "Reserva cancelada.");
        } catch (Exception ex) {
            redirectAttributes.addFlashAttribute("mensajeError", ex.getMessage());
        }
        return "redirect:/panel/reservas";
    }
}
