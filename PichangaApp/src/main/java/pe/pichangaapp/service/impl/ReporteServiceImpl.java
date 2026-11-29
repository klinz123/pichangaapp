package pe.pichangaapp.service.impl;

import lombok.RequiredArgsConstructor;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.DefaultIndexedColorMap;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.pichangaapp.dao.*;
import pe.pichangaapp.domain.*;
import pe.pichangaapp.dto.view.ReporteResumen;
import pe.pichangaapp.dto.view.ResumenAdmin;
import pe.pichangaapp.dto.view.ResumenPanel;
import pe.pichangaapp.service.DisponibilidadService;
import pe.pichangaapp.service.ReporteService;
import pe.pichangaapp.service.exception.ReglaNegocioException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReporteServiceImpl implements ReporteService {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DIA_CORTO = DateTimeFormatter.ofPattern("EEE d", new Locale("es", "PE"));
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final List<EstadoReserva> CONTABLES =
            List.of(EstadoReserva.CONFIRMADA, EstadoReserva.COMPLETADA);
    private static final List<EstadoPago> PAGOS_NETOS =
            List.of(EstadoPago.PAGADO, EstadoPago.REEMBOLSADO_PARCIAL);

    private final CanchaDAO canchaDAO;
    private final ReservaDAO reservaDAO;
    private final PagoDAO pagoDAO;
    private final PichangaDAO pichangaDAO;
    private final CalificacionDAO calificacionDAO;
    private final UsuarioDAO usuarioDAO;
    private final HorarioDAO horarioDAO;
    private final DisponibilidadService disponibilidadService;

    @Override
    @Transactional(readOnly = true)
    public ResumenPanel resumenPropietario(Long propietarioId) {
        LocalDate hoy = LocalDate.now();
        LocalDate inicioMes = hoy.withDayOfMonth(1);
        List<Cancha> canchas = canchaDAO.findByPropietarioIdOrderByNombreAsc(propietarioId);
        List<Cancha> activas = canchas.stream().filter(Cancha::isActiva).toList();

        BigDecimal ingresos = pagoDAO.sumarPagosNetos(propietarioId, inicioMes, hoy);
        Double promedio = calificacionDAO.promedioDelPropietario(propietarioId);

        long franjasTotales = 0;
        long franjasOcupadas = 0;
        for (Cancha cancha : activas) {
            for (var franja : disponibilidadService.franjasDelDia(cancha.getId(), hoy)) {
                if (franja.getEstado() == pe.pichangaapp.dto.view.EstadoFranja.PASADA
                        || franja.getEstado() == pe.pichangaapp.dto.view.EstadoFranja.BLOQUEADA) {
                    continue;
                }
                franjasTotales++;
                if (franja.getEstado() == pe.pichangaapp.dto.view.EstadoFranja.RESERVADA) {
                    franjasOcupadas++;
                }
            }
        }
        double ocupacion = franjasTotales == 0 ? 0
                : Math.round(franjasOcupadas * 1000.0 / franjasTotales) / 10.0;

        List<Reserva> proximas = reservaDAO.listarDelPropietarioEnRango(
                        propietarioId, hoy, hoy.plusDays(7),
                        List.of(EstadoReserva.CONFIRMADA))
                .stream().limit(6).toList();

        LocalDate lunes = hoy.with(java.time.DayOfWeek.MONDAY);
        List<Reserva> semana = reservaDAO.listarDelPropietarioEnRango(
                propietarioId, lunes, lunes.plusDays(6), CONTABLES);
        Map<LocalDate, Long> conteo = semana.stream()
                .collect(Collectors.groupingBy(Reserva::getFecha, Collectors.counting()));
        Map<String, Long> serieSemana = new LinkedHashMap<>();
        for (int i = 0; i < 7; i++) {
            LocalDate dia = lunes.plusDays(i);
            serieSemana.put(dia.format(DIA_CORTO), conteo.getOrDefault(dia, 0L));
        }

        return new ResumenPanel(
                reservaDAO.contarDelDia(propietarioId, hoy),
                ingresos,
                activas.size(),
                ocupacion,
                promedio == null ? 0 : Math.round(promedio * 10) / 10.0,
                pichangaDAO.countByCanchaPropietarioIdAndEstado(propietarioId, EstadoPichanga.ABIERTA),
                proximas,
                serieSemana
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ResumenAdmin resumenAdmin() {
        long reservas = reservaDAO.count();
        return new ResumenAdmin(
                usuarioDAO.count(),
                usuarioDAO.countByRol(Rol.JUGADOR),
                usuarioDAO.countByRol(Rol.PROPIETARIO),
                canchaDAO.count(),
                reservas,
                pichangaDAO.count(),
                usuarioDAO.findByEstadoVerificacionOrderByFechaRegistroAsc(EstadoVerificacion.PENDIENTE).size(),
                pagoDAO.sumarPagosNetosGlobal()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public ReporteResumen reportePropietario(Long propietarioId, LocalDate desde, LocalDate hasta) {
        Rango rango = normalizar(desde, hasta);
        List<Reserva> reservas = reservaDAO.listarDelPropietarioEnRango(
                propietarioId, rango.desde(), rango.hasta(), List.of(EstadoReserva.values()));
        List<Pago> pagos = pagoDAO.findByReservaCanchaPropietarioId(propietarioId).stream()
                .filter(p -> !p.getReserva().getFecha().isBefore(rango.desde())
                        && !p.getReserva().getFecha().isAfter(rango.hasta()))
                .toList();

        BigDecimal ingresos = pagos.stream()
                .filter(p -> PAGOS_NETOS.contains(p.getEstado()))
                .map(p -> p.getMonto().subtract(p.getMontoReembolsado()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        long contables = reservas.stream().filter(r -> CONTABLES.contains(r.getEstado())).count();
        long canceladas = reservas.stream().filter(r -> r.getEstado() == EstadoReserva.CANCELADA).count();
        double calificacion = Optional.ofNullable(
                        calificacionDAO.promedioDelPropietario(propietarioId)).orElse(0.0);
        calificacion = Math.round(calificacion * 10) / 10.0;

        double ocupacion = calcularOcupacion(propietarioId, rango, reservas);
        List<Cancha> canchas = canchaDAO.findByPropietarioIdOrderByNombreAsc(propietarioId);

        Map<LocalDate, List<Reserva>> porFecha = reservas.stream()
                .filter(r -> CONTABLES.contains(r.getEstado()))
                .collect(Collectors.groupingBy(Reserva::getFecha));
        Map<LocalDate, BigDecimal> ingresosPorFecha = pagos.stream()
                .filter(p -> PAGOS_NETOS.contains(p.getEstado()))
                .collect(Collectors.groupingBy(p -> p.getReserva().getFecha(),
                        Collectors.reducing(BigDecimal.ZERO,
                                p -> p.getMonto().subtract(p.getMontoReembolsado()), BigDecimal::add)));

        List<ReporteResumen.SerieDia> serie = new ArrayList<>();
        LocalDate cursor = rango.desde();
        while (!cursor.isAfter(rango.hasta())) {
            List<Reserva> delDia = porFecha.getOrDefault(cursor, List.of());
            serie.add(new ReporteResumen.SerieDia(cursor, cursor.format(DIA_CORTO), delDia.size(),
                    ingresosPorFecha.getOrDefault(cursor, BigDecimal.ZERO)));
            cursor = cursor.plusDays(1);
        }

        Map<Long, List<Reserva>> porCancha = reservas.stream()
                .filter(r -> CONTABLES.contains(r.getEstado()))
                .collect(Collectors.groupingBy(r -> r.getCancha().getId()));
        List<ReporteResumen.IngresoCancha> ingresosCancha = canchas.stream().map(c -> {
            List<Reserva> lista = porCancha.getOrDefault(c.getId(), List.of());
            BigDecimal total = lista.stream().map(Reserva::getPrecioTotal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return new ReporteResumen.IngresoCancha(c.getNombre(), lista.size(), total);
        }).toList();

        Map<String, Long> metodos = new LinkedHashMap<>();
        for (MetodoPago metodo : MetodoPago.values()) {
            long cantidad = pagos.stream()
                    .filter(p -> PAGOS_NETOS.contains(p.getEstado()) && p.getMetodo() == metodo)
                    .count();
            if (cantidad > 0) {
                metodos.put(metodo.getEtiqueta(), cantidad);
            }
        }

        return new ReporteResumen(rango.desde(), rango.hasta(), ingresos, contables, canceladas,
                ocupacion, calificacion, serie, ingresosCancha, metodos);
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarExcel(Long propietarioId, LocalDate desde, LocalDate hasta) {
        Rango rango = normalizar(desde, hasta);
        ReporteResumen resumen = reportePropietario(propietarioId, rango.desde(), rango.hasta());
        List<Reserva> reservas = reservaDAO.listarDelPropietarioEnRango(
                propietarioId, rango.desde(), rango.hasta(), List.of(EstadoReserva.values()));
        Usuario propietario = usuarioDAO.findById(propietarioId).orElse(null);
        String nombrePropietario = propietario != null ? propietario.getNombre() : "Propietario";

        List<Pago> pagos = pagoDAO.findByReservaCanchaPropietarioId(propietarioId);
        Map<Long, Pago> pagoPorReserva = pagos.stream()
                .collect(Collectors.toMap(p -> p.getReserva().getId(), p -> p, (a, b) -> a));

        try (XSSFWorkbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {

            EstilosExcel estilos = new EstilosExcel(libro);

            // Hoja 1: Resumen y KPIs
            Sheet hojaResumen = libro.createSheet("Resumen Ejecutivo");
            hojaResumen.setDisplayGridlines(true);
            int filaR = 0;
            filaR = agregarEncabezadoDocumento(hojaResumen, filaR,
                    "PichangaApp · Reporte Operativo y Financiero",
                    "Propietario: " + nombrePropietario + " | Periodo: " + rango.desde().format(FECHA) + " al " + rango.hasta().format(FECHA),
                    estilos);

            filaR = filaKpi(hojaResumen, filaR, "Ingresos netos", resumen.ingresos(), true, estilos);
            filaR = filaKpi(hojaResumen, filaR, "Reservas confirmadas / completadas", resumen.reservas(), false, estilos);
            filaR = filaKpi(hojaResumen, filaR, "Reservas canceladas", resumen.canceladas(), false, estilos);
            filaR = filaKpi(hojaResumen, filaR, "Ocupación promedio", resumen.ocupacion() + " %", false, estilos);
            filaR = filaKpi(hojaResumen, filaR, "Calificación promedio", resumen.calificacionPromedio() + " / 5.0", false, estilos);
            filaR++;

            // Tabla rendimiento canchas
            filaR = tablaIngresosMejorada(hojaResumen, filaR, resumen, estilos);
            filaR++;

            // Tabla medios de pago
            filaR = tablaMediosPago(hojaResumen, filaR, resumen, estilos);

            hojaResumen.setColumnWidth(0, 32 * 256);
            hojaResumen.setColumnWidth(1, 24 * 256);
            hojaResumen.setColumnWidth(2, 22 * 256);
            hojaResumen.setColumnWidth(3, 18 * 256);

            // Hoja 2: Detalle de Reservas
            Sheet hojaDetalle = libro.createSheet("Detalle de Reservas");
            hojaDetalle.setDisplayGridlines(true);
            String[] cabeceras = {
                    "Código", "Fecha", "Horario", "Cancha", "Cliente", "Teléfono",
                    "Medio Pago", "Estado Reserva", "Total (S/)", "Estado Pago", "Ref. Transacción"
            };

            Row cabRow = hojaDetalle.createRow(0);
            cabRow.setHeightInPoints(24);
            for (int i = 0; i < cabeceras.length; i++) {
                Cell cell = cabRow.createCell(i);
                cell.setCellValue(cabeceras[i]);
                cell.setCellStyle(i == 8 ? estilos.cabeceraDerecha : estilos.cabecera);
            }

            int f = 1;
            for (Reserva reserva : reservas) {
                Row row = hojaDetalle.createRow(f++);
                row.setHeightInPoints(20);
                boolean cebra = (f % 2 == 0);
                CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;
                CellStyle estiloMoneda = cebra ? estilos.monedaCebra : estilos.moneda;

                Pago pago = pagoPorReserva.get(reserva.getId());

                crearCeldaTexto(row, 0, reserva.getCodigo(), estiloTexto);
                crearCeldaTexto(row, 1, reserva.getFecha().format(FECHA), estiloTexto);
                crearCeldaTexto(row, 2, reserva.getHoraInicio() + " - " + reserva.getHoraFin(), estiloTexto);
                crearCeldaTexto(row, 3, reserva.getCancha().getNombre(), estiloTexto);
                crearCeldaTexto(row, 4, reserva.getUsuario().getNombre(), estiloTexto);
                crearCeldaTexto(row, 5, reserva.getUsuario().getTelefono() != null ? reserva.getUsuario().getTelefono() : "-", estiloTexto);
                crearCeldaTexto(row, 6, pago != null ? pago.getMetodo().getEtiqueta() : "-", estiloTexto);
                crearCeldaTexto(row, 7, reserva.getEstado().getEtiqueta(), estiloTexto);

                Cell cellTotal = row.createCell(8);
                cellTotal.setCellValue(reserva.getPrecioTotal().doubleValue());
                cellTotal.setCellStyle(estiloMoneda);

                crearCeldaTexto(row, 9, pago != null ? pago.getEstado().getEtiqueta() : (reserva.estaVigente() ? "Pendiente" : "-"), estiloTexto);
                crearCeldaTexto(row, 10, pago != null && pago.getTransaccionId() != null ? pago.getTransaccionId() : "-", estiloTexto);
            }

            // Fila de Total general
            if (f > 1) {
                Row totalRow = hojaDetalle.createRow(f);
                totalRow.setHeightInPoints(22);
                for (int i = 0; i < cabeceras.length; i++) {
                    Cell c = totalRow.createCell(i);
                    c.setCellStyle(estilos.totalTexto);
                }
                totalRow.getCell(7).setCellValue("TOTAL FACTURADO:");
                Cell cellTotalSum = totalRow.getCell(8);
                cellTotalSum.setCellFormula("SUM(I2:I" + f + ")");
                cellTotalSum.setCellStyle(estilos.totalMoneda);

                hojaDetalle.setAutoFilter(new CellRangeAddress(0, f - 1, 0, cabeceras.length - 1));
            }

            for (int i = 0; i < cabeceras.length; i++) {
                hojaDetalle.autoSizeColumn(i);
                hojaDetalle.setColumnWidth(i, Math.min(hojaDetalle.getColumnWidth(i) + 1200, 12000));
            }

            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte Excel del propietario.", ex);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarExcelAdmin(LocalDate desde, LocalDate hasta) {
        Rango rango = normalizar(desde, hasta);
        List<Reserva> reservas = reservaDAO.listarEnRango(
                rango.desde(), rango.hasta(), List.of(EstadoReserva.values()));
        List<Pago> pagos = pagoDAO.findAll();
        Map<Long, Pago> pagoPorReserva = pagos.stream()
                .collect(Collectors.toMap(p -> p.getReserva().getId(), p -> p, (a, b) -> a));

        List<Cancha> canchas = canchaDAO.findAllByOrderByNombreAsc();
        List<Usuario> usuarios = usuarioDAO.findAllByOrderByFechaRegistroDesc();

        try (XSSFWorkbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {

            EstilosExcel estilos = new EstilosExcel(libro);

            // Hoja 1: Auditoría de Reservas
            Sheet hojaReservas = libro.createSheet("Auditoría de Reservas");
            hojaReservas.setDisplayGridlines(true);
            String[] cabReservas = {
                    "Código", "Fecha", "Horario", "Cancha", "Propietario", "Distrito",
                    "Cliente", "Teléfono Cliente", "Medio Pago", "Estado Reserva",
                    "Monto Total (S/)", "Estado Pago", "ID Transacción"
            };

            Row cabRowR = hojaReservas.createRow(0);
            cabRowR.setHeightInPoints(24);
            for (int i = 0; i < cabReservas.length; i++) {
                Cell cell = cabRowR.createCell(i);
                cell.setCellValue(cabReservas[i]);
                cell.setCellStyle(i == 10 ? estilos.cabeceraDerecha : estilos.cabecera);
            }

            int fR = 1;
            for (Reserva reserva : reservas) {
                Row row = hojaReservas.createRow(fR++);
                row.setHeightInPoints(20);
                boolean cebra = (fR % 2 == 0);
                CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;
                CellStyle estiloMoneda = cebra ? estilos.monedaCebra : estilos.moneda;
                Pago pago = pagoPorReserva.get(reserva.getId());

                crearCeldaTexto(row, 0, reserva.getCodigo(), estiloTexto);
                crearCeldaTexto(row, 1, reserva.getFecha().format(FECHA), estiloTexto);
                crearCeldaTexto(row, 2, reserva.getHoraInicio() + " - " + reserva.getHoraFin(), estiloTexto);
                crearCeldaTexto(row, 3, reserva.getCancha().getNombre(), estiloTexto);
                crearCeldaTexto(row, 4, reserva.getCancha().getPropietario().getNombre(), estiloTexto);
                crearCeldaTexto(row, 5, reserva.getCancha().getDistrito(), estiloTexto);
                crearCeldaTexto(row, 6, reserva.getUsuario().getNombre(), estiloTexto);
                crearCeldaTexto(row, 7, reserva.getUsuario().getTelefono() != null ? reserva.getUsuario().getTelefono() : "-", estiloTexto);
                crearCeldaTexto(row, 8, pago != null ? pago.getMetodo().getEtiqueta() : "-", estiloTexto);
                crearCeldaTexto(row, 9, reserva.getEstado().getEtiqueta(), estiloTexto);

                Cell cellTotal = row.createCell(10);
                cellTotal.setCellValue(reserva.getPrecioTotal().doubleValue());
                cellTotal.setCellStyle(estiloMoneda);

                crearCeldaTexto(row, 11, pago != null ? pago.getEstado().getEtiqueta() : (reserva.estaVigente() ? "Pendiente" : "-"), estiloTexto);
                crearCeldaTexto(row, 12, pago != null && pago.getTransaccionId() != null ? pago.getTransaccionId() : "-", estiloTexto);
            }

            if (fR > 1) {
                Row totalRow = hojaReservas.createRow(fR);
                totalRow.setHeightInPoints(22);
                for (int i = 0; i < cabReservas.length; i++) {
                    Cell c = totalRow.createCell(i);
                    c.setCellStyle(estilos.totalTexto);
                }
                totalRow.getCell(9).setCellValue("TOTAL GENERAL:");
                Cell cellTotalSum = totalRow.getCell(10);
                cellTotalSum.setCellFormula("SUM(K2:K" + fR + ")");
                cellTotalSum.setCellStyle(estilos.totalMoneda);

                hojaReservas.setAutoFilter(new CellRangeAddress(0, fR - 1, 0, cabReservas.length - 1));
            }

            for (int i = 0; i < cabReservas.length; i++) {
                hojaReservas.autoSizeColumn(i);
                hojaReservas.setColumnWidth(i, Math.min(hojaReservas.getColumnWidth(i) + 1200, 12000));
            }

            // Hoja 2: Directorio de Canchas
            poblarHojaCanchas(libro, canchas, estilos);

            // Hoja 3: Directorio de Usuarios
            poblarHojaUsuarios(libro, usuarios, estilos);

            // Hoja 4: Resumen de Plataforma
            Sheet hojaAdminResumen = libro.createSheet("Resumen Ejecutivo");
            hojaAdminResumen.setDisplayGridlines(true);
            int filaA = 0;
            filaA = agregarEncabezadoDocumento(hojaAdminResumen, filaA,
                    "PichangaApp · Panel de Control de Administración",
                    "Auditoría Global | Periodo de Reservas: " + rango.desde().format(FECHA) + " al " + rango.hasta().format(FECHA),
                    estilos);

            long totalUsuarios = usuarios.size();
            long totalJugadores = usuarios.stream().filter(u -> u.getRol() == Rol.JUGADOR).count();
            long totalPropietarios = usuarios.stream().filter(u -> u.getRol() == Rol.PROPIETARIO).count();
            long totalCanchas = canchas.size();
            long canchasActivas = canchas.stream().filter(Cancha::isActiva).count();
            long totalReservasRango = reservas.size();
            BigDecimal volumenTransaccionado = reservas.stream()
                    .filter(r -> CONTABLES.contains(r.getEstado()))
                    .map(Reserva::getPrecioTotal)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            filaA = filaKpi(hojaAdminResumen, filaA, "Volumen bruto transaccionado (GMV en rango)", volumenTransaccionado, true, estilos);
            filaA = filaKpi(hojaAdminResumen, filaA, "Total reservas del periodo", totalReservasRango, false, estilos);
            filaA = filaKpi(hojaAdminResumen, filaA, "Total usuarios registrados", totalUsuarios, false, estilos);
            filaA = filaKpi(hojaAdminResumen, filaA, "Total jugadores", totalJugadores, false, estilos);
            filaA = filaKpi(hojaAdminResumen, filaA, "Total propietarios", totalPropietarios, false, estilos);
            filaA = filaKpi(hojaAdminResumen, filaA, "Total canchas (Activas / Total)", canchasActivas + " de " + totalCanchas, false, estilos);

            hojaAdminResumen.setColumnWidth(0, 36 * 256);
            hojaAdminResumen.setColumnWidth(1, 28 * 256);

            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte Excel de administración.", ex);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarUsuariosExcel() {
        List<Usuario> usuarios = usuarioDAO.findAllByOrderByFechaRegistroDesc();
        try (XSSFWorkbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            EstilosExcel estilos = new EstilosExcel(libro);
            poblarHojaUsuarios(libro, usuarios, estilos);
            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo exportar la lista de usuarios.", ex);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarCanchasExcel() {
        List<Cancha> canchas = canchaDAO.findAllByOrderByNombreAsc();
        try (XSSFWorkbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            EstilosExcel estilos = new EstilosExcel(libro);
            poblarHojaCanchas(libro, canchas, estilos);
            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo exportar la lista de canchas.", ex);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarCsv(Long propietarioId, LocalDate desde, LocalDate hasta) {
        Rango rango = normalizar(desde, hasta);
        List<Reserva> reservas = reservaDAO.listarDelPropietarioEnRango(
                propietarioId, rango.desde(), rango.hasta(), List.of(EstadoReserva.values()));

        CSVFormat formato = CSVFormat.DEFAULT.builder()
                .setDelimiter(';')
                .setHeader("Codigo", "Fecha", "Hora inicio", "Hora fin", "Cancha", "Cliente",
                        "Estado", "Total", "Pagado")
                .setRecordSeparator("\r\n")
                .build();

        try (ByteArrayOutputStream salida = new ByteArrayOutputStream();
             OutputStreamWriter writer = new OutputStreamWriter(salida, StandardCharsets.UTF_8)) {
            salida.write('\uFEFF');
            try (CSVPrinter printer = new CSVPrinter(writer, formato)) {
                for (Reserva reserva : reservas) {
                    printer.printRecord(
                            reserva.getCodigo(),
                            reserva.getFecha().format(FECHA),
                            reserva.getHoraInicio(),
                            reserva.getHoraFin(),
                            reserva.getCancha().getNombre(),
                            reserva.getUsuario().getNombre(),
                            reserva.getEstado().getEtiqueta(),
                            reserva.getPrecioTotal().toPlainString(),
                            reserva.estaVigente() ? "Si" : "No");
                }
            }
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte CSV.", ex);
        }
    }

    private void poblarHojaCanchas(XSSFWorkbook libro, List<Cancha> canchas, EstilosExcel estilos) {
        Sheet hoja = libro.createSheet("Directorio de Canchas");
        hoja.setDisplayGridlines(true);
        String[] cabeceras = {
                "ID", "Nombre Cancha", "Propietario", "Email Propietario", "Distrito",
                "Dirección", "Superficie", "Capacidad", "Precio/Hora (S/)",
                "Hora Apertura", "Hora Cierre", "Estado"
        };
        Row cabRow = hoja.createRow(0);
        cabRow.setHeightInPoints(24);
        for (int i = 0; i < cabeceras.length; i++) {
            Cell cell = cabRow.createCell(i);
            cell.setCellValue(cabeceras[i]);
            cell.setCellStyle(i == 8 ? estilos.cabeceraDerecha : estilos.cabecera);
        }
        int f = 1;
        for (Cancha c : canchas) {
            Row row = hoja.createRow(f++);
            row.setHeightInPoints(20);
            boolean cebra = (f % 2 == 0);
            CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;
            CellStyle estiloMoneda = cebra ? estilos.monedaCebra : estilos.moneda;

            row.createCell(0).setCellValue(c.getId());
            row.getCell(0).setCellStyle(estiloTexto);
            crearCeldaTexto(row, 1, c.getNombre(), estiloTexto);
            crearCeldaTexto(row, 2, c.getPropietario().getNombre(), estiloTexto);
            crearCeldaTexto(row, 3, c.getPropietario().getEmail(), estiloTexto);
            crearCeldaTexto(row, 4, c.getDistrito(), estiloTexto);
            crearCeldaTexto(row, 5, c.getDireccion(), estiloTexto);
            crearCeldaTexto(row, 6, c.getSuperficie() != null ? c.getSuperficie().getEtiqueta() : "-", estiloTexto);
            row.createCell(7).setCellValue(c.getCapacidad());
            row.getCell(7).setCellStyle(estiloTexto);

            Cell cellPrecio = row.createCell(8);
            cellPrecio.setCellValue(c.getPrecioHora().doubleValue());
            cellPrecio.setCellStyle(estiloMoneda);

            crearCeldaTexto(row, 9, c.getHoraApertura() != null ? c.getHoraApertura().toString() : "-", estiloTexto);
            crearCeldaTexto(row, 10, c.getHoraCierre() != null ? c.getHoraCierre().toString() : "-", estiloTexto);
            crearCeldaTexto(row, 11, c.isActiva() ? "Activa" : "Inactiva", estiloTexto);
        }
        if (f > 1) {
            hoja.setAutoFilter(new CellRangeAddress(0, f - 1, 0, cabeceras.length - 1));
        }
        for (int i = 0; i < cabeceras.length; i++) {
            hoja.autoSizeColumn(i);
            hoja.setColumnWidth(i, Math.min(hoja.getColumnWidth(i) + 1200, 12000));
        }
    }

    private void poblarHojaUsuarios(XSSFWorkbook libro, List<Usuario> usuarios, EstilosExcel estilos) {
        Sheet hoja = libro.createSheet("Directorio de Usuarios");
        hoja.setDisplayGridlines(true);
        String[] cabeceras = {
                "ID", "Nombre", "Email", "Teléfono", "Rol", "Tipo Doc.",
                "N° Documento", "Verificado", "Estado Verificación", "Estado Cuenta", "Fecha Registro"
        };
        Row cabRow = hoja.createRow(0);
        cabRow.setHeightInPoints(24);
        for (int i = 0; i < cabeceras.length; i++) {
            Cell cell = cabRow.createCell(i);
            cell.setCellValue(cabeceras[i]);
            cell.setCellStyle(estilos.cabecera);
        }
        int f = 1;
        for (Usuario u : usuarios) {
            Row row = hoja.createRow(f++);
            row.setHeightInPoints(20);
            boolean cebra = (f % 2 == 0);
            CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;

            row.createCell(0).setCellValue(u.getId());
            row.getCell(0).setCellStyle(estiloTexto);
            crearCeldaTexto(row, 1, u.getNombre(), estiloTexto);
            crearCeldaTexto(row, 2, u.getEmail(), estiloTexto);
            crearCeldaTexto(row, 3, u.getTelefono() != null ? u.getTelefono() : "-", estiloTexto);
            crearCeldaTexto(row, 4, u.getRol() != null ? u.getRol().getEtiqueta() : "-", estiloTexto);
            crearCeldaTexto(row, 5, u.getDocumentoTipo() != null ? u.getDocumentoTipo().getEtiqueta() : "-", estiloTexto);
            crearCeldaTexto(row, 6, u.getDocumentoNumero() != null ? u.getDocumentoNumero() : "-", estiloTexto);
            crearCeldaTexto(row, 7, u.isVerificado() ? "Sí" : "No", estiloTexto);
            crearCeldaTexto(row, 8, u.getEstadoVerificacion() != null ? u.getEstadoVerificacion().getEtiqueta() : "-", estiloTexto);
            crearCeldaTexto(row, 9, u.isActivo() ? "Activo" : "Bloqueado", estiloTexto);
            crearCeldaTexto(row, 10, u.getFechaRegistro() != null ? u.getFechaRegistro().format(FECHA_HORA) : "-", estiloTexto);
        }
        if (f > 1) {
            hoja.setAutoFilter(new CellRangeAddress(0, f - 1, 0, cabeceras.length - 1));
        }
        for (int i = 0; i < cabeceras.length; i++) {
            hoja.autoSizeColumn(i);
            hoja.setColumnWidth(i, Math.min(hoja.getColumnWidth(i) + 1200, 12000));
        }
    }

    private int agregarEncabezadoDocumento(Sheet hoja, int fila, String titulo, String subtitulo, EstilosExcel estilos) {
        Row rowTit = hoja.createRow(fila++);
        rowTit.setHeightInPoints(24);
        Cell cTit = rowTit.createCell(0);
        cTit.setCellValue(titulo);
        cTit.setCellStyle(estilos.titulo);

        Row rowSub = hoja.createRow(fila++);
        rowSub.setHeightInPoints(18);
        Cell cSub = rowSub.createCell(0);
        cSub.setCellValue(subtitulo);
        cSub.setCellStyle(estilos.subtitulo);

        return fila + 1;
    }

    private int filaKpi(Sheet hoja, int fila, String etiqueta, Object valor, boolean esMoneda, EstilosExcel estilos) {
        Row row = hoja.createRow(fila++);
        row.setHeightInPoints(20);
        Cell c0 = row.createCell(0);
        c0.setCellValue(etiqueta);
        c0.setCellStyle(estilos.kpiEtiqueta);

        Cell c1 = row.createCell(1);
        if (esMoneda && valor instanceof BigDecimal bd) {
            c1.setCellValue(bd.doubleValue());
            c1.setCellStyle(estilos.kpiMoneda);
        } else if (valor instanceof Number num) {
            c1.setCellValue(num.doubleValue());
            c1.setCellStyle(estilos.kpiValor);
        } else {
            c1.setCellValue(String.valueOf(valor));
            c1.setCellStyle(estilos.kpiValor);
        }
        return fila;
    }

    private void crearCeldaTexto(Row row, int col, String texto, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(texto != null ? texto : "");
        cell.setCellStyle(estilo);
    }

    private int tablaIngresosMejorada(Sheet hoja, int fila, ReporteResumen resumen, EstilosExcel estilos) {
        Row titRow = hoja.createRow(fila++);
        titRow.setHeightInPoints(20);
        Cell titCell = titRow.createCell(0);
        titCell.setCellValue("Rendimiento por Cancha");
        titCell.setCellStyle(estilos.kpiValor);

        Row cabRow = hoja.createRow(fila++);
        cabRow.setHeightInPoints(22);
        cabRow.createCell(0).setCellValue("Cancha");
        cabRow.getCell(0).setCellStyle(estilos.cabecera);
        cabRow.createCell(1).setCellValue("Reservas");
        cabRow.getCell(1).setCellStyle(estilos.cabeceraDerecha);
        cabRow.createCell(2).setCellValue("Ingresos Facturados");
        cabRow.getCell(2).setCellStyle(estilos.cabeceraDerecha);

        int inicioFila = fila + 1;
        for (ReporteResumen.IngresoCancha item : resumen.porCancha()) {
            Row row = hoja.createRow(fila++);
            row.setHeightInPoints(20);
            boolean cebra = (fila % 2 == 0);
            CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;
            CellStyle estiloMoneda = cebra ? estilos.monedaCebra : estilos.moneda;

            crearCeldaTexto(row, 0, item.cancha(), estiloTexto);
            Cell cRes = row.createCell(1);
            cRes.setCellValue(item.reservas());
            cRes.setCellStyle(estilos.datoDerecha);

            Cell cIng = row.createCell(2);
            cIng.setCellValue(item.ingresos().doubleValue());
            cIng.setCellStyle(estiloMoneda);
        }

        if (!resumen.porCancha().isEmpty()) {
            Row totalRow = hoja.createRow(fila++);
            totalRow.setHeightInPoints(22);
            Cell c0 = totalRow.createCell(0);
            c0.setCellValue("TOTAL:");
            c0.setCellStyle(estilos.totalTexto);

            Cell c1 = totalRow.createCell(1);
            c1.setCellFormula("SUM(B" + inicioFila + ":B" + (fila - 1) + ")");
            c1.setCellStyle(estilos.totalTexto);

            Cell c2 = totalRow.createCell(2);
            c2.setCellFormula("SUM(C" + inicioFila + ":C" + (fila - 1) + ")");
            c2.setCellStyle(estilos.totalMoneda);
        }

        return fila;
    }

    private int tablaMediosPago(Sheet hoja, int fila, ReporteResumen resumen, EstilosExcel estilos) {
        if (resumen.metodosPago() == null || resumen.metodosPago().isEmpty()) {
            return fila;
        }
        Row titRow = hoja.createRow(fila++);
        titRow.setHeightInPoints(20);
        Cell titCell = titRow.createCell(0);
        titCell.setCellValue("Distribución por Método de Pago");
        titCell.setCellStyle(estilos.kpiValor);

        Row cabRow = hoja.createRow(fila++);
        cabRow.setHeightInPoints(22);
        cabRow.createCell(0).setCellValue("Método de Pago");
        cabRow.getCell(0).setCellStyle(estilos.cabecera);
        cabRow.createCell(1).setCellValue("N° Transacciones");
        cabRow.getCell(1).setCellStyle(estilos.cabeceraDerecha);

        for (Map.Entry<String, Long> entry : resumen.metodosPago().entrySet()) {
            Row row = hoja.createRow(fila++);
            row.setHeightInPoints(20);
            boolean cebra = (fila % 2 == 0);
            CellStyle estiloTexto = cebra ? estilos.datoCebra : estilos.dato;

            crearCeldaTexto(row, 0, entry.getKey(), estiloTexto);
            Cell cVal = row.createCell(1);
            cVal.setCellValue(entry.getValue());
            cVal.setCellStyle(estilos.datoDerecha);
        }
        return fila;
    }

    private double calcularOcupacion(Long propietarioId, Rango rango, List<Reserva> reservas) {
        List<Cancha> canchas = canchaDAO.findByPropietarioIdOrderByNombreAsc(propietarioId).stream()
                .filter(Cancha::isActiva).toList();
        if (canchas.isEmpty()) {
            return 0;
        }
        Map<Long, Map<Integer, Horario>> horarios = new HashMap<>();
        for (Cancha cancha : canchas) {
            Map<Integer, Horario> porDia = new HashMap<>();
            for (Horario horario : horarioDAO.findByCanchaIdOrderByDiaSemanaAsc(cancha.getId())) {
                porDia.put(horario.getDiaSemana(), horario);
            }
            horarios.put(cancha.getId(), porDia);
        }

        long horasDisponibles = 0;
        LocalDate cursor = rango.desde();
        while (!cursor.isAfter(rango.hasta())) {
            for (Cancha cancha : canchas) {
                Horario horario = horarios.get(cancha.getId()).get(cursor.getDayOfWeek().getValue());
                if (horario != null) {
                    if (horario.isActivo()) {
                        horasDisponibles += Duration.between(
                                horario.getHoraApertura(), horario.getHoraCierre()).toHours();
                    }
                } else {
                    horasDisponibles += Duration.between(
                            cancha.getHoraApertura(), cancha.getHoraCierre()).toHours();
                }
            }
            cursor = cursor.plusDays(1);
        }
        if (horasDisponibles <= 0) {
            return 0;
        }
        long horasReservadas = reservas.stream()
                .filter(r -> CONTABLES.contains(r.getEstado()))
                .mapToLong(r -> Duration.between(r.getHoraInicio(), r.getHoraFin()).toHours())
                .sum();
        double porcentaje = horasReservadas * 100.0 / horasDisponibles;
        return Math.round(Math.min(porcentaje, 100) * 10) / 10.0;
    }

    private Rango normalizar(LocalDate desde, LocalDate hasta) {
        LocalDate hoy = LocalDate.now();
        LocalDate fin = hasta == null ? hoy : hasta;
        LocalDate inicio = desde == null ? fin.minusDays(29) : desde;
        if (inicio.isAfter(fin)) {
            LocalDate temporal = inicio;
            inicio = fin;
            fin = temporal;
        }
        if (Duration.between(inicio.atStartOfDay(), fin.atStartOfDay()).toDays() > 365) {
            throw new ReglaNegocioException("El rango del reporte no puede superar 365 días.");
        }
        if (fin.isAfter(hoy.plusYears(1))) {
            throw new ReglaNegocioException("El rango del reporte no es válido.");
        }
        return new Rango(inicio, fin);
    }

    private record Rango(LocalDate desde, LocalDate hasta) {
    }

    private static class EstilosExcel {
        final CellStyle titulo;
        final CellStyle subtitulo;
        final CellStyle cabecera;
        final CellStyle cabeceraDerecha;
        final CellStyle dato;
        final CellStyle datoDerecha;
        final CellStyle datoCebra;
        final CellStyle moneda;
        final CellStyle monedaCebra;
        final CellStyle totalTexto;
        final CellStyle totalMoneda;
        final CellStyle kpiEtiqueta;
        final CellStyle kpiValor;
        final CellStyle kpiMoneda;

        EstilosExcel(XSSFWorkbook libro) {
            DefaultIndexedColorMap colorMap = new DefaultIndexedColorMap();
            XSSFColor verdePichanga = new XSSFColor(new java.awt.Color(20, 104, 60), colorMap); // #14683C
            XSSFColor fondoCebra = new XSSFColor(new java.awt.Color(246, 248, 243), colorMap); // #F6F8F3
            XSSFColor fondoTotal = new XSSFColor(new java.awt.Color(231, 246, 236), colorMap); // #E7F6EC
            XSSFColor lineaGris = new XSSFColor(new java.awt.Color(203, 214, 203), colorMap);  // #CBD6CB

            Font fuenteTitulo = libro.createFont();
            fuenteTitulo.setFontName("Segoe UI");
            fuenteTitulo.setBold(true);
            fuenteTitulo.setFontHeightInPoints((short) 14);

            titulo = libro.createCellStyle();
            titulo.setFont(fuenteTitulo);

            Font fuenteSub = libro.createFont();
            fuenteSub.setFontName("Segoe UI");
            fuenteSub.setFontHeightInPoints((short) 10);
            fuenteSub.setColor(IndexedColors.GREY_50_PERCENT.getIndex());

            subtitulo = libro.createCellStyle();
            subtitulo.setFont(fuenteSub);

            Font fuenteCabecera = libro.createFont();
            fuenteCabecera.setFontName("Segoe UI");
            fuenteCabecera.setBold(true);
            fuenteCabecera.setColor(IndexedColors.WHITE.getIndex());
            fuenteCabecera.setFontHeightInPoints((short) 10);

            XSSFCellStyle cab = libro.createCellStyle();
            cab.setFont(fuenteCabecera);
            cab.setFillForegroundColor(verdePichanga);
            cab.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            cab.setAlignment(HorizontalAlignment.LEFT);
            cab.setVerticalAlignment(VerticalAlignment.CENTER);
            cabecera = cab;

            XSSFCellStyle cabD = libro.createCellStyle();
            cabD.setFont(fuenteCabecera);
            cabD.setFillForegroundColor(verdePichanga);
            cabD.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            cabD.setAlignment(HorizontalAlignment.RIGHT);
            cabD.setVerticalAlignment(VerticalAlignment.CENTER);
            cabeceraDerecha = cabD;

            Font fuenteNormal = libro.createFont();
            fuenteNormal.setFontName("Segoe UI");
            fuenteNormal.setFontHeightInPoints((short) 10);

            XSSFCellStyle d = libro.createCellStyle();
            d.setFont(fuenteNormal);
            d.setBorderBottom(BorderStyle.THIN);
            d.setBottomBorderColor(lineaGris);
            dato = d;

            XSSFCellStyle dDer = libro.createCellStyle();
            dDer.setFont(fuenteNormal);
            dDer.setAlignment(HorizontalAlignment.RIGHT);
            dDer.setBorderBottom(BorderStyle.THIN);
            dDer.setBottomBorderColor(lineaGris);
            datoDerecha = dDer;

            XSSFCellStyle dC = libro.createCellStyle();
            dC.setFont(fuenteNormal);
            dC.setFillForegroundColor(fondoCebra);
            dC.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            dC.setBorderBottom(BorderStyle.THIN);
            dC.setBottomBorderColor(lineaGris);
            datoCebra = dC;

            short formatoMoneda = libro.createDataFormat().getFormat("\"S/ \"#,##0.00");

            XSSFCellStyle m = libro.createCellStyle();
            m.setFont(fuenteNormal);
            m.setDataFormat(formatoMoneda);
            m.setAlignment(HorizontalAlignment.RIGHT);
            m.setBorderBottom(BorderStyle.THIN);
            m.setBottomBorderColor(lineaGris);
            moneda = m;

            XSSFCellStyle mC = libro.createCellStyle();
            mC.setFont(fuenteNormal);
            mC.setDataFormat(formatoMoneda);
            mC.setAlignment(HorizontalAlignment.RIGHT);
            mC.setFillForegroundColor(fondoCebra);
            mC.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            mC.setBorderBottom(BorderStyle.THIN);
            mC.setBottomBorderColor(lineaGris);
            monedaCebra = mC;

            Font fuenteTotal = libro.createFont();
            fuenteTotal.setFontName("Segoe UI");
            fuenteTotal.setBold(true);
            fuenteTotal.setFontHeightInPoints((short) 10);

            XSSFCellStyle tT = libro.createCellStyle();
            tT.setFont(fuenteTotal);
            tT.setFillForegroundColor(fondoTotal);
            tT.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            tT.setBorderTop(BorderStyle.THIN);
            tT.setBorderBottom(BorderStyle.DOUBLE);
            tT.setAlignment(HorizontalAlignment.RIGHT);
            totalTexto = tT;

            XSSFCellStyle tM = libro.createCellStyle();
            tM.setFont(fuenteTotal);
            tM.setDataFormat(formatoMoneda);
            tM.setFillForegroundColor(fondoTotal);
            tM.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            tM.setBorderTop(BorderStyle.THIN);
            tM.setBorderBottom(BorderStyle.DOUBLE);
            tM.setAlignment(HorizontalAlignment.RIGHT);
            totalMoneda = tM;

            kpiEtiqueta = libro.createCellStyle();
            kpiEtiqueta.setFont(fuenteNormal);
            kpiEtiqueta.setAlignment(HorizontalAlignment.LEFT);

            kpiValor = libro.createCellStyle();
            kpiValor.setFont(fuenteTotal);
            kpiValor.setAlignment(HorizontalAlignment.RIGHT);

            kpiMoneda = libro.createCellStyle();
            kpiMoneda.setFont(fuenteTotal);
            kpiMoneda.setDataFormat(formatoMoneda);
            kpiMoneda.setAlignment(HorizontalAlignment.RIGHT);
        }
    }
}
