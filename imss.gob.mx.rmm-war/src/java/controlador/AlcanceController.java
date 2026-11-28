package controlador;

import jakarta.ejb.EJB;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.stream.Collectors;
import logica_negocio.Alcance;
import logica_negocio.CatalogoUnidadesBean;
import logica_negocio.Permiso;
import modelo.Equipo;
import modelo.UnidadHomologada;

/**
 * Alcance del usuario en sesión (qué unidades puede ver), calculado una vez por
 * petición: así, si el jefe le cambia las unidades a cargo, se nota en la
 * siguiente página sin cerrar sesión.
 *
 * Lo usan los controladores para filtrar listas y para negar el acceso a la
 * ficha de un equipo de otra unidad, y la plantilla para el aviso "No tienes
 * unidades asignadas" (#{alcance.sinUnidades}).
 *
 * @author kyriux
 */
@Named("alcance")
@RequestScoped
public class AlcanceController {

    @EJB
    private CatalogoUnidadesBean catalogoBean;

    @Inject
    private AuthController authCtrl;

    private Alcance alcance;

    public Alcance get() {
        if (alcance == null) {
            if (authCtrl.getUsuario() == null) {
                alcance = Alcance.deUnidades(null);
            } else if (authCtrl.tienePermiso(Permiso.VER_TODAS_UNIDADES.name())) {
                alcance = Alcance.total();
            } else {
                alcance = Alcance.deUnidades(catalogoBean.unidadesACargo(authCtrl.getUsuario().getIdUsuario())
                        .stream().map(UnidadHomologada::getIdUnidadHomologada).collect(Collectors.toList()));
            }
        }
        return alcance;
    }

    public boolean isTotal() {
        return get().isTotal();
    }

    public boolean isSinUnidades() {
        return get().isSinUnidades();
    }

    public boolean permite(Equipo e) {
        return get().permite(e);
    }

    /** Para f:viewAction de las fichas: null si puede verlo; si no, a "Acceso denegado". */
    public String exigir(Equipo e) {
        return e == null || get().permite(e) ? null : AuthController.ACCESO_DENEGADO + "?faces-redirect=true&alcance=true";
    }
}
