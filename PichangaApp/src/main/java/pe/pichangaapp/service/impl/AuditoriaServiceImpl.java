package pe.pichangaapp.service.impl;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.DefaultIndexedColorMap;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import pe.pichangaapp.dao.AuditoriaLogDAO;
import pe.pichangaapp.dao.spec.AuditoriaSpecifications;
import pe.pichangaapp.domain.AuditoriaLog;
import pe.pichangaapp.domain.Rol;
import pe.pichangaapp.security.UsuarioPrincipal;
import pe.pichangaapp.service.AuditoriaService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuditoriaServiceImpl implements AuditoriaService {

    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

    private final AuditoriaLogDAO auditoriaLogDAO;

    @Override
    @Transactional
    public void registrar(String usuarioEmail, String usuarioNombre, Rol rol, String accion,
                          String modulo, String detalle, String ip, String nivel) {
        try {
            AuditoriaLog registro = new AuditoriaLog();
            registro.setFechaHora(LocalDateTime.now());
            registro.setUsuarioEmail(usuarioEmail);
            registro.setUsuarioNombre(usuarioNombre);
            registro.setRol(rol);
            registro.setAccion(StringUtils.defaultIfBlank(accion, "ACCION"));
            registro.setModulo(StringUtils.defaultIfBlank(modulo, "GENERAL"));
            registro.setDetalle(StringUtils.defaultIfBlank(detalle, "-"));
            registro.setIp(ip);
            registro.setNivel(StringUtils.defaultIfBlank(nivel, "INFO"));

            auditoriaLogDAO.save(registro);
        } catch (Exception ex) {
            log.warn("No se pudo guardar registro de auditoria: {}", ex.getMessage());
        }
    }

    @Override
    @Transactional
    public void registrar(String accion, String modulo, String detalle, String nivel) {
        try {
            AuditoriaLog registro = new AuditoriaLog();
            registro.setFechaHora(LocalDateTime.now());
            registro.setAccion(StringUtils.defaultIfBlank(accion, "ACCION"));
            registro.setModulo(StringUtils.defaultIfBlank(modulo, "GENERAL"));
            registro.setDetalle(StringUtils.defaultIfBlank(detalle, "-"));
            registro.setNivel(StringUtils.defaultIfBlank(nivel, "INFO"));
            registro.setIp(obtenerIpActual());

            rellenarUsuarioActual(registro);

            auditoriaLogDAO.save(registro);
        } catch (Exception ex) {
            log.warn("No se pudo guardar registro de auditoria: {}", ex.getMessage());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AuditoriaLog> listar(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q, Pageable pageable) {
        Specification<AuditoriaLog> spec = AuditoriaSpecifications.conFiltros(modulo, nivel, desde, hasta, q);
        Pageable ordenado = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "fechaHora")
        );
        return auditoriaLogDAO.findAll(spec, ordenado);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AuditoriaLog> listarTodosFiltrados(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q) {
        Specification<AuditoriaLog> spec = AuditoriaSpecifications.conFiltros(modulo, nivel, desde, hasta, q);
        return auditoriaLogDAO.findAll(spec, Sort.by(Sort.Direction.DESC, "fechaHora"));
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportarExcel(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q) {
        List<AuditoriaLog> logs = listarTodosFiltrados(modulo, nivel, desde, hasta, q);

        try (XSSFWorkbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {

            DefaultIndexedColorMap colorMap = new DefaultIndexedColorMap();
            XSSFColor verdePichanga = new XSSFColor(new java.awt.Color(20, 104, 60), colorMap); // #14683C
            XSSFColor fondoCebra = new XSSFColor(new java.awt.Color(246, 248, 243), colorMap); // #F6F8F3
            XSSFColor lineaGris = new XSSFColor(new java.awt.Color(203, 214, 203), colorMap);  // #CBD6CB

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

            Font fuenteNormal = libro.createFont();
            fuenteNormal.setFontName("Segoe UI");
            fuenteNormal.setFontHeightInPoints((short) 10);

            XSSFCellStyle dato = libro.createCellStyle();
            dato.setFont(fuenteNormal);
            dato.setBorderBottom(BorderStyle.THIN);
            dato.setBottomBorderColor(lineaGris);

            XSSFCellStyle datoCebra = libro.createCellStyle();
            datoCebra.setFont(fuenteNormal);
            datoCebra.setFillForegroundColor(fondoCebra);
            datoCebra.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            datoCebra.setBorderBottom(BorderStyle.THIN);
            datoCebra.setBottomBorderColor(lineaGris);

            Sheet hoja = libro.createSheet("Registro de Auditoría");
            hoja.setDisplayGridlines(true);

            String[] cabeceras = {
                    "ID", "Fecha y Hora", "Usuario", "Email", "Rol",
                    "Módulo", "Acción", "Detalle", "IP", "Nivel"
            };

            Row cabRow = hoja.createRow(0);
            cabRow.setHeightInPoints(24);
            for (int i = 0; i < cabeceras.length; i++) {
                Cell cell = cabRow.createCell(i);
                cell.setCellValue(cabeceras[i]);
                cell.setCellStyle(cab);
            }

            int f = 1;
            for (AuditoriaLog item : logs) {
                Row row = hoja.createRow(f++);
                row.setHeightInPoints(20);
                boolean cebra = (f % 2 == 0);
                CellStyle estilo = cebra ? datoCebra : dato;

                row.createCell(0).setCellValue(item.getId());
                row.getCell(0).setCellStyle(estilo);

                crearCelda(row, 1, item.getFechaHora() != null ? item.getFechaHora().format(FECHA_HORA) : "-", estilo);
                crearCelda(row, 2, item.getUsuarioNombre() != null ? item.getUsuarioNombre() : "-", estilo);
                crearCelda(row, 3, item.getUsuarioEmail() != null ? item.getUsuarioEmail() : "-", estilo);
                crearCelda(row, 4, item.getRol() != null ? item.getRol().getEtiqueta() : "-", estilo);
                crearCelda(row, 5, item.getModulo(), estilo);
                crearCelda(row, 6, item.getAccion(), estilo);
                crearCelda(row, 7, item.getDetalle(), estilo);
                crearCelda(row, 8, item.getIp() != null ? item.getIp() : "-", estilo);
                crearCelda(row, 9, item.getNivel(), estilo);
            }

            if (f > 1) {
                hoja.setAutoFilter(new CellRangeAddress(0, f - 1, 0, cabeceras.length - 1));
            }

            for (int i = 0; i < cabeceras.length; i++) {
                hoja.autoSizeColumn(i);
                hoja.setColumnWidth(i, Math.min(hoja.getColumnWidth(i) + 1200, 14000));
            }

            libro.write(salida);
            return salida.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("No se pudo generar el reporte de auditoría en Excel.", ex);
        }
    }

    private void crearCelda(Row row, int col, String texto, CellStyle estilo) {
        Cell cell = row.createCell(col);
        cell.setCellValue(texto != null ? texto : "");
        cell.setCellStyle(estilo);
    }

    private String obtenerIpActual() {
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null && attrs.getRequest() != null) {
                HttpServletRequest request = attrs.getRequest();
                String xForwarded = request.getHeader("X-Forwarded-For");
                if (StringUtils.isNotBlank(xForwarded)) {
                    return xForwarded.split(",")[0].trim();
                }
                return request.getRemoteAddr();
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private void rellenarUsuarioActual(AuditoriaLog logItem) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
                if (auth.getPrincipal() instanceof UsuarioPrincipal principal) {
                    logItem.setUsuarioEmail(principal.getUsername());
                    logItem.setUsuarioNombre(principal.getNombre());
                    logItem.setRol(principal.getRol());
                    return;
                }
                logItem.setUsuarioEmail(auth.getName());
            }
        } catch (Exception ignored) {
        }
    }
}
