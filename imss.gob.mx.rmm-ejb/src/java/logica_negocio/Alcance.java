package logica_negocio;

import java.io.Serializable;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import modelo.Area;
import modelo.Equipo;
import modelo.UnidadHomologada;

/**
 * Qué unidades puede ver el usuario en sesión.
 *
 *   - Con el permiso VER_TODAS_UNIDADES: todo el OOAD (total).
 *   - Sin él: sólo las unidades que tiene a su cargo (Administración → Unidades,
 *     tabla unidad_responsable). Si no tiene ninguna, no ve ningún dato.
 *
 * Los equipos sin área o sin unidad homologada sólo los ve quien tiene alcance total.
 * Lo arma AlcanceController (WAR) en cada petición, para que un cambio de
 * asignación se note sin cerrar sesión.
 *
 * @author kyriux
 */
public final class Alcance implements Serializable {

    private static final long serialVersionUID = 1L;

    private static final Alcance TOTAL = new Alcance(true, Collections.emptySet());

    private final boolean total;
    private final Set<Short> unidades;

    private Alcance(boolean total, Set<Short> unidades) {
        this.total = total;
        this.unidades = unidades;
    }

    public static Alcance total() {
        return TOTAL;
    }

    public static Alcance deUnidades(Collection<Short> ids) {
        Set<Short> s = new LinkedHashSet<>();
        if (ids != null) {
            ids.stream().filter(java.util.Objects::nonNull).forEach(s::add);
        }
        return new Alcance(false, Collections.unmodifiableSet(s));
    }

    /** ¿Ve todo el OOAD? */
    public boolean isTotal() {
        return total;
    }

    /** Unidades a su cargo (vacío si es total). */
    public Set<Short> getUnidades() {
        return unidades;
    }

    /** Sin alcance total y sin unidades asignadas: no ve nada. */
    public boolean isSinUnidades() {
        return !total && unidades.isEmpty();
    }

    public boolean permite(Short idUnidadHomologada) {
        return total || (idUnidadHomologada != null && unidades.contains(idUnidadHomologada));
    }

    public boolean permite(UnidadHomologada u) {
        return total || (u != null && permite(u.getIdUnidadHomologada()));
    }

    public boolean permite(Equipo e) {
        return total || (e != null && permite(unidadDe(e)));
    }

    /** Deja sólo los elementos cuyo equipo puede ver. */
    public <T> List<T> filtrar(List<T> lista, Function<T, Equipo> equipo) {
        if (total || lista == null) {
            return lista;
        }
        return lista.stream().filter(x -> permite(equipo.apply(x))).collect(Collectors.toList());
    }

    /** Deja sólo los elementos cuya unidad puede ver (filas que ya traen el id de la unidad). */
    public <T> List<T> filtrarPorUnidad(List<T> lista, Function<T, Short> unidad) {
        if (total || lista == null) {
            return lista;
        }
        return lista.stream().filter(x -> permite(unidad.apply(x))).collect(Collectors.toList());
    }

    /** Deja sólo las unidades que puede ver (listas de selección). */
    public List<UnidadHomologada> filtrarUnidades(List<UnidadHomologada> lista) {
        if (total || lista == null) {
            return lista;
        }
        return lista.stream().filter(this::permite).collect(Collectors.toList());
    }

    /** id de la unidad homologada del área del equipo, o null. */
    public static Short unidadDe(Equipo e) {
        Area a = e == null ? null : e.getIdArea();
        UnidadHomologada u = a == null ? null : a.getIdUnidadHomologada();
        return u == null ? null : u.getIdUnidadHomologada();
    }
}
