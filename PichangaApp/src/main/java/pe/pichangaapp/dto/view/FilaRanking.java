package pe.pichangaapp.dto.view;

import java.math.BigDecimal;

/* Fila para el ranking de canchas más reservadas. */
public record FilaRanking(String titulo, String subtitulo, long reservas, BigDecimal ingresos, int porcentaje) {
}
