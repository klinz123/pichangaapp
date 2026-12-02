package pe.pichangaapp.dto.view;

/* Punto de la serie temporal para el gráfico del dashboard. */
public record PuntoSerie(String etiqueta, long valor, int altura, boolean actual) {
}
