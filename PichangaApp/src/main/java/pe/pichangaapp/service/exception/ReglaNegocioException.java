package pe.pichangaapp.service.exception;

/* Excepción cuando una operación rompe una regla de negocio. */
public class ReglaNegocioException extends RuntimeException {

    public ReglaNegocioException(String mensaje) {
        super(mensaje);
    }
}
