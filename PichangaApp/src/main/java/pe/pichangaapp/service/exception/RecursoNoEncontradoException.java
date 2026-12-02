package pe.pichangaapp.service.exception;

/* Recurso no encontrado o sin permiso para verlo. */
public class RecursoNoEncontradoException extends RuntimeException {

    public RecursoNoEncontradoException(String mensaje) {
        super(mensaje);
    }
}
