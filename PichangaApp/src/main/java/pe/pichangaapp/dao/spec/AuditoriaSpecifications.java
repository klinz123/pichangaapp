package pe.pichangaapp.dao.spec;

import jakarta.persistence.criteria.Predicate;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.jpa.domain.Specification;
import pe.pichangaapp.domain.AuditoriaLog;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public final class AuditoriaSpecifications {

    private AuditoriaSpecifications() {
    }

    public static Specification<AuditoriaLog> conFiltros(String modulo, String nivel, LocalDate desde, LocalDate hasta, String q) {
        return (root, query, cb) -> {
            List<Predicate> predicados = new ArrayList<>();

            if (StringUtils.isNotBlank(modulo)) {
                predicados.add(cb.equal(cb.upper(root.get("modulo")), modulo.trim().toUpperCase()));
            }
            if (StringUtils.isNotBlank(nivel)) {
                predicados.add(cb.equal(cb.upper(root.get("nivel")), nivel.trim().toUpperCase()));
            }
            if (desde != null) {
                predicados.add(cb.greaterThanOrEqualTo(root.get("fechaHora"), desde.atStartOfDay()));
            }
            if (hasta != null) {
                predicados.add(cb.lessThanOrEqualTo(root.get("fechaHora"), hasta.atTime(LocalTime.MAX)));
            }
            if (StringUtils.isNotBlank(q)) {
                String patron = "%" + q.trim().toLowerCase() + "%";
                predicados.add(cb.or(
                        cb.like(cb.lower(root.get("detalle")), patron),
                        cb.like(cb.lower(root.get("usuarioEmail")), patron),
                        cb.like(cb.lower(root.get("usuarioNombre")), patron),
                        cb.like(cb.lower(root.get("accion")), patron)
                ));
            }

            return cb.and(predicados.toArray(new Predicate[0]));
        };
    }
}
