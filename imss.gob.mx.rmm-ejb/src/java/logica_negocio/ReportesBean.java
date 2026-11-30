package logica_negocio;

import acceso_datos.ReportesFacade;
import acceso_datos.SlaFacade;
import acceso_datos.UnidadHomologadaFacade;
import excepciones.Excepciones;
import jakarta.ejb.EJB;
import jakarta.ejb.LocalBean;
import jakarta.ejb.Stateless;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import modelo.Area;
import modelo.Equipo;
import modelo.Incidencia;
import modelo.Region;
import modelo.SesionMonitoreo;
import modelo.Sla;
import modelo.UnidadHomologada;

/**
 * Reportes → Disponibilidad, SLA e incidencias (HU-13).
 *
 * Disponibilidad: tiempo con sesión de monitoreo abierta (el agente reportando)
 * entre el tiempo que el equipo debía estar monitoreado en el periodo. El tiempo
 * esperado empieza en el alta del equipo (si fue dentro del periodo) y termina en
 * su baja o en "ahora". Los agregados (unidad, región, global) suman tiempos, no
 * promedian porcentajes.
 *
 * Metas: se usa la más específica para la unidad: UNIDAD &gt; REGION &gt; GLOBAL
 * (Administración → Metas SLA).
 *
 * Incidencias dentro del SLA: el límite es la meta "Tiempo de resolución" de la
 * unidad del equipo. Cuentan como fuera las resueltas tarde y las pendientes que
 * ya rebasaron el límite; las pendientes todavía en plazo no entran al cálculo.
 *
 * Tiempo de primera atención: no se puede calcular porque la incidencia no guarda
 * la hora en que pasa a "En proceso"; se reporta como no disponible.
 *
 * @author kyriux
 */
@Stateless
@LocalBean
public class ReportesBean {

    /** Estados del semáforo (también son la clase CSS de la vista). */
    public static final String CUMPLE = "cumple";
    public static final String CERCA = "cerca";
    public static final String NO_CUMPLE = "no-cumple";
    public static final String SIN_META = "sin-meta";
    public static final String SIN_DATOS = "sin-datos";
    public static final String NO_DISPONIBLE = "no-disponible";

    /** Estado de una incidencia respecto a su SLA. */
    public static final String SLA_DENTRO = "Dentro";
    public static final String SLA_FUERA = "Fuera";
    public static final String SLA_VENCIDA = "Vencida";
    public static final String SLA_EN_PLAZO = "En plazo";
    public static final String SLA_SIN_META = "Sin meta";

    /** Periodo máximo del reporte. */
    public static final int MAX_DIAS = 366;

    /** "A punto de cumplir": a 2 puntos de la meta (%) o hasta 10 % arriba (horas). */
    private static final double MARGEN_PUNTOS = 2;
    private static final double MARGEN_HORAS = 0.10;

    private static final long HORA_MS = 3_600_000L;
    private static final long DIA_MS = 24 * HORA_MS;

    @EJB
    private ReportesFacade reportesFacade;

    @EJB
    private SlaFacade slaFacade;

    @EJB
    private UnidadHomologadaFacade unidadFacade;

    /**
     * Genera el reporte del periodo [desde, hasta) con las unidades del alcance.
     *
     * @param idRegion filtro por región (null = todas)
     * @param idUnidad filtro por unidad (null = todas las del alcance)
     */
    public Reporte generar(Alcance alcance, Date desde, Date hasta, Short idRegion, Short idUnidad) {
        Validacion.requerido(desde, "desde", "Indique la fecha inicial del periodo");
        Validacion.requerido(hasta, "hasta", "Indique la fecha final del periodo");
        long ahora = System.currentTimeMillis();
        if (!desde.before(hasta)) {
            throw new Excepciones("hasta", "La fecha final debe ser posterior a la inicial");
        }
        if (desde.getTime() >= ahora) {
            throw new Excepciones("desde", "El periodo no puede empezar en el futuro");
        }
        if (hasta.getTime() - desde.getTime() > MAX_DIAS * DIA_MS) {
            throw new Excepciones("hasta", "El periodo no puede ser mayor a " + MAX_DIAS + " días");
        }
        Alcance alc = alcance == null ? Alcance.deUnidades(null) : alcance;
        if (idUnidad != null && !alc.permite(idUnidad)) {
            throw new Excepciones("unidad", "No tiene a su cargo la unidad seleccionada");
        }

        Metas metas = new Metas(slaFacade.findAll());
        Reporte r = new Reporte(desde, hasta, new Date(ahora));

        // Meta del encabezado: la de la unidad filtrada, la de la región o la global
        Short regionMeta = idRegion;
        if (idUnidad != null && regionMeta == null) {
            UnidadHomologada u = unidadFacade.find(idUnidad);
            regionMeta = u == null || u.getIdRegion() == null ? null : u.getIdRegion().getIdRegion();
        }
        r.metasPorUnidad = idUnidad == null;

        if (alc.isSinUnidades()) {
            r.indicadores = indicadores(metas, regionMeta, idUnidad, new Acumulado(), r);
            return r;
        }
        Collection<Short> unidades = alc.isTotal() ? null : alc.getUnidades();

        List<Equipo> equipos = reportesFacade.equiposDelPeriodo(unidades, idRegion, idUnidad, desde, hasta);
        Map<Integer, List<SesionMonitoreo>> sesiones = new HashMap<>();
        for (SesionMonitoreo s : reportesFacade.sesionesDelPeriodo(unidades, idRegion, idUnidad, desde, hasta)) {
            sesiones.computeIfAbsent(s.getIdEquipo().getIdEquipo(), k -> new ArrayList<>()).add(s);
        }
        List<Incidencia> incidencias = reportesFacade.incidenciasDelPeriodo(unidades, idRegion, idUnidad, desde, hasta);

        Map<Short, FilaUnidad> porUnidad = new LinkedHashMap<>();
        Map<Integer, FilaTecnico> porTecnico = new LinkedHashMap<>();
        Acumulado global = new Acumulado();

        // ---- Disponibilidad por equipo
        for (Equipo e : equipos) {
            FilaUnidad fu = porUnidad.computeIfAbsent(Alcance.unidadDe(e), k -> nuevaFilaUnidad(e, metas));
            FilaEquipo fe = disponibilidadEquipo(e, sesiones.getOrDefault(e.getIdEquipo(), List.of()),
                    desde.getTime(), hasta.getTime(), ahora);
            if (fe.esperadoMs <= 0) {
                continue;   // no existió dentro del periodo
            }
            fe.unidad = fu.unidad;
            fe.region = fu.region;
            fe.meta = fu.metaDisponibilidad;
            fe.estado = semaforo(IndicadorSla.DISPONIBILIDAD, fe.disponibilidad, fe.meta);
            r.equipos.add(fe);
            fu.acumulado.sumarEquipo(fe);
            global.sumarEquipo(fe);
        }

        // ---- Incidencias
        for (Incidencia i : incidencias) {
            Equipo e = i.getIdEquipo();
            FilaUnidad fu = porUnidad.computeIfAbsent(Alcance.unidadDe(e), k -> nuevaFilaUnidad(e, metas));
            FilaIncidencia fi = incidencia(i, fu, ahora);
            r.incidencias.add(fi);
            fu.acumulado.sumarIncidencia(fi);
            global.sumarIncidencia(fi);
            porTecnico.computeIfAbsent(fi.idTecnico == null ? 0 : fi.idTecnico,
                    k -> new FilaTecnico(fi.idTecnico, fi.tecnico)).acumulado.sumarIncidencia(fi);
            r.contar(r.porPrioridad, fi.prioridad);
            r.contar(r.porEstado, fi.estado);
        }

        // ---- Filas por unidad
        for (FilaUnidad fu : porUnidad.values()) {
            fu.cerrar();
            r.unidades.add(fu);
        }
        r.unidades.sort(Comparator.comparing((FilaUnidad f) -> f.region == null ? "~" : f.region)
                .thenComparing(f -> f.unidad == null ? "~" : f.unidad));
        r.equipos.sort(Comparator.comparing((FilaEquipo f) -> f.disponibilidad == null ? 101 : f.disponibilidad)
                .thenComparing(f -> f.hostname == null ? "" : f.hostname));

        r.indicadores = indicadores(metas, regionMeta, idUnidad, global, r);

        // ---- Por técnico (HU-13: "agrupables por técnico"): contra la meta del encabezado
        Double metaEnTiempo = metas.para(IndicadorSla.INCIDENCIAS_EN_TIEMPO, regionMeta, idUnidad);
        Double metaResolucion = metas.para(IndicadorSla.TIEMPO_RESOLUCION, regionMeta, idUnidad);
        for (FilaTecnico ft : porTecnico.values()) {
            ft.cerrar(metaEnTiempo, metaResolucion);
            r.tecnicos.add(ft);
        }
        r.tecnicos.sort(Comparator.comparingLong(FilaTecnico::getAsignadas).reversed()
                .thenComparing(FilaTecnico::getNombre));
        r.totalEquipos = global.equipos;
        r.totalIncidencias = incidencias.size();
        return r;
    }

    // ------------------------------------------------------------------
    // Disponibilidad
    // ------------------------------------------------------------------

    /**
     * Tiempo esperado y tiempo cubierto por sesiones del equipo dentro del periodo.
     * Las sesiones traslapadas se unen para no contar el mismo tiempo dos veces.
     */
    static FilaEquipo disponibilidadEquipo(Equipo e, List<SesionMonitoreo> sesiones,
            long desde, long hasta, long ahora) {
        long ini = desde;
        if (e.getFechaRegistro() != null) {
            ini = Math.max(ini, e.getFechaRegistro().getTime());
        }
        long fin = Math.min(hasta, ahora);
        if (e.getFechaBaja() != null) {
            fin = Math.min(fin, e.getFechaBaja().getTime());
        }

        FilaEquipo f = new FilaEquipo();
        f.idEquipo = e.getIdEquipo();
        f.hostname = e.getHostname();
        f.estadoConexion = e.getEstadoConexion();
        f.esperadoMs = Math.max(0, fin - ini);
        if (f.esperadoMs == 0) {
            return f;
        }

        List<long[]> tramos = new ArrayList<>();
        for (SesionMonitoreo s : sesiones) {
            if (s.getInicioSesion() == null) {
                continue;
            }
            long sIni = Math.max(ini, s.getInicioSesion().getTime());
            long sFin = Math.min(fin, finDeSesion(s, e, ahora));
            if (sFin > sIni) {
                tramos.add(new long[]{sIni, sFin});
            }
            if (Boolean.TRUE.equals(s.getDesconexionAbrupta()) && s.getFinSesion() != null
                    && s.getFinSesion().getTime() >= ini && s.getFinSesion().getTime() < fin) {
                f.desconexionesAbruptas++;
            }
        }
        tramos.sort(Comparator.comparingLong(t -> t[0]));
        long cubierto = 0;
        long abiertoIni = -1;
        long abiertoFin = -1;
        for (long[] t : tramos) {
            if (t[0] > abiertoFin) {
                cubierto += abiertoFin - abiertoIni;
                abiertoIni = t[0];
                abiertoFin = t[1];
            } else {
                abiertoFin = Math.max(abiertoFin, t[1]);
            }
        }
        cubierto += abiertoFin - abiertoIni;

        f.cubiertoMs = Math.min(cubierto, f.esperadoMs);
        f.disponibilidad = redondear(f.cubiertoMs * 100.0 / f.esperadoMs);
        f.horasFuera = redondear((f.esperadoMs - f.cubiertoMs) / (double) HORA_MS);
        return f;
    }

    /**
     * Fin de la sesión. Una sesión sin cerrar cuenta hasta ahora si el equipo sigue
     * reportando; si no, hasta su última señal (p. ej. el servidor estuvo apagado y
     * nadie la cerró).
     */
    private static long finDeSesion(SesionMonitoreo s, Equipo e, long ahora) {
        if (s.getFinSesion() != null) {
            return s.getFinSesion().getTime();
        }
        String estado = e.getEstadoConexion();
        if ("ONLINE".equals(estado) || "ALERTA".equals(estado)) {
            return ahora;
        }
        Date ultima = e.getUltimaSenal();
        return ultima != null ? Math.max(ultima.getTime(), s.getInicioSesion().getTime()) : s.getInicioSesion().getTime();
    }

    // ------------------------------------------------------------------
    // Incidencias
    // ------------------------------------------------------------------

    private static FilaIncidencia incidencia(Incidencia i, FilaUnidad fu, long ahora) {
        FilaIncidencia f = new FilaIncidencia();
        f.folio = IncidenciasBean.codigo(i);
        f.hostname = i.getIdEquipo() == null ? "—" : i.getIdEquipo().getHostname();
        f.unidad = fu.unidad;
        f.prioridad = texto(i.getPrioridad());
        f.estado = etiquetaEstado(i.getEstado());
        f.origen = texto(i.getOrigen());
        f.fechaRegistro = i.getFechaRegistro();
        f.fechaResolucion = i.getFechaResolucion();
        f.limiteHoras = fu.metaResolucion;
        f.idTecnico = i.getIdUsuario() == null ? null : i.getIdUsuario().getIdUsuario();
        f.tecnico = i.getIdUsuario() == null ? "Sin asignar" : i.getIdUsuario().getNombre();

        long registro = i.getFechaRegistro().getTime();
        if (i.getFechaResolucion() != null) {
            f.resuelta = true;
            f.horasResolucion = redondear(Math.max(0, i.getFechaResolucion().getTime() - registro) / (double) HORA_MS);
        }
        if (f.limiteHoras == null) {
            f.sla = SLA_SIN_META;
        } else if (f.resuelta) {
            f.sla = f.horasResolucion <= f.limiteHoras ? SLA_DENTRO : SLA_FUERA;
        } else {
            double antiguedad = (ahora - registro) / (double) HORA_MS;
            f.sla = antiguedad > f.limiteHoras ? SLA_VENCIDA : SLA_EN_PLAZO;
        }
        return f;
    }

    /** "EnProceso" → "En proceso", "resuelta" → "Resuelta". */
    static String etiquetaEstado(String estado) {
        if (estado == null || estado.isBlank()) {
            return "—";
        }
        String e = estado.trim().replace('_', ' ').toLowerCase(Locale.ROOT);
        if (e.equals("enproceso") || e.equals("en proceso")) {
            return "En proceso";
        }
        return Character.toUpperCase(e.charAt(0)) + e.substring(1);
    }

    private static String texto(String s) {
        return s == null || s.isBlank() ? "—" : s.trim();
    }

    // ------------------------------------------------------------------
    // Metas e indicadores
    // ------------------------------------------------------------------

    private static FilaUnidad nuevaFilaUnidad(Equipo e, Metas metas) {
        Area a = e == null ? null : e.getIdArea();
        UnidadHomologada u = a == null ? null : a.getIdUnidadHomologada();
        Region reg = u == null ? null : u.getIdRegion();
        FilaUnidad f = new FilaUnidad();
        f.idUnidad = u == null ? null : u.getIdUnidadHomologada();
        f.unidad = u == null ? "Sin unidad asignada" : u.getNombre();
        f.region = reg == null ? null : reg.getNombre();
        Short idReg = reg == null ? null : reg.getIdRegion();
        f.metaDisponibilidad = metas.para(IndicadorSla.DISPONIBILIDAD, idReg, f.idUnidad);
        f.metaEnTiempo = metas.para(IndicadorSla.INCIDENCIAS_EN_TIEMPO, idReg, f.idUnidad);
        f.metaResolucion = metas.para(IndicadorSla.TIEMPO_RESOLUCION, idReg, f.idUnidad);
        return f;
    }

    private static List<Indicador> indicadores(Metas metas, Short idRegion, Short idUnidad, Acumulado g, Reporte r) {
        List<Indicador> l = new ArrayList<>();
        for (IndicadorSla ind : IndicadorSla.values()) {
            Indicador x = new Indicador(ind);
            x.meta = metas.para(ind, idRegion, idUnidad);
            switch (ind) {
                case DISPONIBILIDAD -> {
                    x.valor = g.disponibilidad();
                    x.detalle = g.equipos + " equipos · " + formatoHoras(g.esperadoMs - g.cubiertoMs) + " sin reportar";
                }
                case INCIDENCIAS_EN_TIEMPO -> {
                    x.valor = g.enTiempo();
                    x.detalle = g.dentro + " dentro · " + g.fuera + " fuera"
                            + (g.enPlazo > 0 ? " · " + g.enPlazo + " en plazo" : "")
                            + (g.sinMeta > 0 ? " · " + g.sinMeta + " sin meta de resolución" : "");
                }
                case TIEMPO_RESOLUCION -> {
                    x.valor = g.resolucionPromedio();
                    x.detalle = g.resueltas + " incidencias resueltas";
                }
                case TIEMPO_ATENCION -> {
                    x.disponible = false;
                    x.detalle = "No disponible: el sistema todavía no registra la hora en que se inicia la atención";
                }
                default -> {
                }
            }
            x.estado = x.disponible ? semaforo(ind, x.valor, x.meta) : NO_DISPONIBLE;
            l.add(x);
        }
        return l;
    }

    /** Semáforo de un valor contra su meta. */
    static String semaforo(IndicadorSla ind, Double valor, Double meta) {
        if (valor == null) {
            return SIN_DATOS;
        }
        if (meta == null) {
            return SIN_META;
        }
        if ("%".equals(ind.getUnidadMedida())) {
            return valor >= meta ? CUMPLE : valor >= meta - MARGEN_PUNTOS ? CERCA : NO_CUMPLE;
        }
        return valor <= meta ? CUMPLE : valor <= meta * (1 + MARGEN_HORAS) ? CERCA : NO_CUMPLE;
    }

    /** Texto del semáforo para la vista y la exportación. */
    public static String etiquetaSemaforo(String estado) {
        if (estado == null) {
            return "";
        }
        return switch (estado) {
            case CUMPLE -> "Cumple";
            case CERCA -> "Cerca de la meta";
            case NO_CUMPLE -> "No cumple";
            case SIN_META -> "Sin meta";
            case SIN_DATOS -> "Sin datos";
            case NO_DISPONIBLE -> "No disponible";
            default -> estado;
        };
    }

    static double redondear(double v) {
        return Math.round(v * 100) / 100.0;
    }

    /** "35 min", "12.5 h". */
    static String formatoHoras(long ms) {
        if (ms < HORA_MS) {
            return Math.max(0, ms / 60000) + " min";
        }
        return String.format(Locale.ROOT, "%.1f h", ms / (double) HORA_MS);
    }

    /** Metas SLA cargadas una vez; resuelve la más específica en memoria. */
    private static final class Metas {

        private final Map<String, Double> valores = new HashMap<>();

        Metas(List<Sla> lista) {
            for (Sla s : lista) {
                valores.put(clave(s.getNombreIndicador(), s.getAmbito(), s.getValorAmbito()), s.getMetaValor());
            }
        }

        Double para(IndicadorSla ind, Short idRegion, Short idUnidad) {
            Double v = null;
            if (idUnidad != null) {
                v = valores.get(clave(ind.getNombre(), MetasSlaBean.AMBITO_UNIDAD, idUnidad.toString()));
            }
            if (v == null && idRegion != null) {
                v = valores.get(clave(ind.getNombre(), MetasSlaBean.AMBITO_REGION, idRegion.toString()));
            }
            if (v == null) {
                v = valores.get(clave(ind.getNombre(), MetasSlaBean.AMBITO_GLOBAL, null));
            }
            return v;
        }

        private static String clave(String indicador, String ambito, String valor) {
            String a = ambito == null ? "" : ambito.trim().toUpperCase(Locale.ROOT);
            String v = MetasSlaBean.AMBITO_GLOBAL.equals(a) || valor == null ? "" : valor.trim();
            return indicador + "|" + a + "|" + v;
        }
    }

    // ------------------------------------------------------------------
    // Resultado
    // ------------------------------------------------------------------

    /** Sumas de tiempos y de incidencias (de una unidad o de todo el reporte). */
    static final class Acumulado implements Serializable {

        private static final long serialVersionUID = 1L;
        long equipos;
        long esperadoMs;
        long cubiertoMs;
        long desconexionesAbruptas;
        long incidencias;
        long resueltas;
        double sumaHorasResolucion;
        long dentro;
        long fuera;
        long enPlazo;
        long sinMeta;

        void sumarEquipo(FilaEquipo f) {
            equipos++;
            esperadoMs += f.esperadoMs;
            cubiertoMs += f.cubiertoMs;
            desconexionesAbruptas += f.desconexionesAbruptas;
        }

        void sumarIncidencia(FilaIncidencia f) {
            incidencias++;
            if (f.resuelta) {
                resueltas++;
                sumaHorasResolucion += f.horasResolucion;
            }
            switch (f.sla) {
                case SLA_DENTRO -> dentro++;
                case SLA_FUERA, SLA_VENCIDA -> fuera++;
                case SLA_EN_PLAZO -> enPlazo++;
                default -> sinMeta++;
            }
        }

        Double disponibilidad() {
            return esperadoMs == 0 ? null : redondear(cubiertoMs * 100.0 / esperadoMs);
        }

        Double enTiempo() {
            return dentro + fuera == 0 ? null : redondear(dentro * 100.0 / (dentro + fuera));
        }

        Double resolucionPromedio() {
            return resueltas == 0 ? null : redondear(sumaHorasResolucion / resueltas);
        }
    }

    public static final class Reporte implements Serializable {

        private static final long serialVersionUID = 1L;
        private final Date desde;
        private final Date hasta;
        private final Date generado;
        List<Indicador> indicadores = new ArrayList<>();
        final List<FilaUnidad> unidades = new ArrayList<>();
        final List<FilaEquipo> equipos = new ArrayList<>();
        final List<FilaIncidencia> incidencias = new ArrayList<>();
        final List<FilaTecnico> tecnicos = new ArrayList<>();
        final Map<String, Long> porPrioridad = new LinkedHashMap<>();
        final Map<String, Long> porEstado = new LinkedHashMap<>();
        long totalEquipos;
        long totalIncidencias;
        boolean metasPorUnidad;

        Reporte(Date desde, Date hasta, Date generado) {
            this.desde = desde;
            this.hasta = hasta;
            this.generado = generado;
            for (String p : IncidenciasBean.PRIORIDADES) {
                porPrioridad.put(p, 0L);
            }
        }

        void contar(Map<String, Long> m, String clave) {
            m.merge(clave, 1L, Long::sum);
        }

        public Date getDesde() {
            return desde;
        }

        /** Fin del periodo (exclusivo). */
        public Date getHasta() {
            return hasta;
        }

        public Date getGenerado() {
            return generado;
        }

        public List<Indicador> getIndicadores() {
            return indicadores;
        }

        public List<FilaUnidad> getUnidades() {
            return unidades;
        }

        public List<FilaEquipo> getEquipos() {
            return equipos;
        }

        public List<FilaIncidencia> getIncidencias() {
            return incidencias;
        }

        /** Incidencias del periodo agrupadas por técnico asignado (el de más incidencias primero). */
        public List<FilaTecnico> getTecnicos() {
            return tecnicos;
        }

        /** Indicador del encabezado por código (para las gráficas y la exportación). */
        public Indicador indicador(String codigo) {
            return indicadores.stream().filter(i -> i.getCodigo().equals(codigo)).findFirst().orElse(null);
        }

        public List<Map.Entry<String, Long>> getPorPrioridad() {
            return new ArrayList<>(porPrioridad.entrySet());
        }

        public List<Map.Entry<String, Long>> getPorEstado() {
            return new ArrayList<>(porEstado.entrySet());
        }

        public long getTotalEquipos() {
            return totalEquipos;
        }

        public long getTotalIncidencias() {
            return totalIncidencias;
        }

        /** La meta del encabezado es general; cada unidad se compara con la suya en la tabla. */
        public boolean isMetasPorUnidad() {
            return metasPorUnidad;
        }

        public boolean isVacio() {
            return equipos.isEmpty() && incidencias.isEmpty();
        }
    }

    public static final class Indicador implements Serializable {

        private static final long serialVersionUID = 1L;
        private final String codigo;
        private final String nombre;
        private final String unidadMedida;
        Double valor;
        Double meta;
        String estado;
        String detalle;
        boolean disponible = true;

        Indicador(IndicadorSla i) {
            this.codigo = i.getCodigo();
            this.nombre = i.getNombre();
            this.unidadMedida = i.getUnidadMedida();
        }

        public String getCodigo() {
            return codigo;
        }

        public String getNombre() {
            return nombre;
        }

        public String getUnidadMedida() {
            return unidadMedida;
        }

        public Double getValor() {
            return valor;
        }

        public Double getMeta() {
            return meta;
        }

        public String getEstado() {
            return estado;
        }

        public String getEtiquetaEstado() {
            return etiquetaSemaforo(estado);
        }

        public String getDetalle() {
            return detalle;
        }

        public boolean isDisponible() {
            return disponible;
        }

        public boolean isPorcentaje() {
            return "%".equals(unidadMedida);
        }
    }

    public static final class FilaUnidad implements Serializable {

        private static final long serialVersionUID = 1L;
        Short idUnidad;
        String unidad;
        String region;
        Double metaDisponibilidad;
        Double metaEnTiempo;
        Double metaResolucion;
        final Acumulado acumulado = new Acumulado();
        Double disponibilidad;
        Double enTiempo;
        Double resolucionPromedio;
        String estadoDisponibilidad;
        String estadoEnTiempo;
        String estadoResolucion;

        void cerrar() {
            disponibilidad = acumulado.disponibilidad();
            enTiempo = acumulado.enTiempo();
            resolucionPromedio = acumulado.resolucionPromedio();
            estadoDisponibilidad = semaforo(IndicadorSla.DISPONIBILIDAD, disponibilidad, metaDisponibilidad);
            estadoEnTiempo = semaforo(IndicadorSla.INCIDENCIAS_EN_TIEMPO, enTiempo, metaEnTiempo);
            estadoResolucion = semaforo(IndicadorSla.TIEMPO_RESOLUCION, resolucionPromedio, metaResolucion);
        }

        public Short getIdUnidad() {
            return idUnidad;
        }

        public String getUnidad() {
            return unidad;
        }

        public String getRegion() {
            return region == null ? "—" : region;
        }

        public long getEquipos() {
            return acumulado.equipos;
        }

        public Double getDisponibilidad() {
            return disponibilidad;
        }

        public Double getMetaDisponibilidad() {
            return metaDisponibilidad;
        }

        public String getEstadoDisponibilidad() {
            return estadoDisponibilidad;
        }

        public String getEtiquetaDisponibilidad() {
            return etiquetaSemaforo(estadoDisponibilidad);
        }

        public long getDesconexionesAbruptas() {
            return acumulado.desconexionesAbruptas;
        }

        public long getIncidencias() {
            return acumulado.incidencias;
        }

        public long getDentroSla() {
            return acumulado.dentro;
        }

        public long getFueraSla() {
            return acumulado.fuera;
        }

        public Double getEnTiempo() {
            return enTiempo;
        }

        public Double getMetaEnTiempo() {
            return metaEnTiempo;
        }

        public String getEstadoEnTiempo() {
            return estadoEnTiempo;
        }

        public String getEtiquetaEnTiempo() {
            return etiquetaSemaforo(estadoEnTiempo);
        }

        public Double getResolucionPromedio() {
            return resolucionPromedio;
        }

        public Double getMetaResolucion() {
            return metaResolucion;
        }

        public String getEstadoResolucion() {
            return estadoResolucion;
        }

        public String getEtiquetaResolucion() {
            return etiquetaSemaforo(estadoResolucion);
        }
    }

    /** Incidencias del periodo de un técnico (o "Sin asignar"). */
    public static final class FilaTecnico implements Serializable {

        private static final long serialVersionUID = 1L;
        private final Integer idUsuario;
        private final String nombre;
        final Acumulado acumulado = new Acumulado();
        Double enTiempo;
        Double resolucionPromedio;
        Double metaEnTiempo;
        Double metaResolucion;
        String estadoEnTiempo;
        String estadoResolucion;

        FilaTecnico(Integer idUsuario, String nombre) {
            this.idUsuario = idUsuario;
            this.nombre = nombre == null ? "Sin asignar" : nombre;
        }

        void cerrar(Double metaEnTiempo, Double metaResolucion) {
            this.metaEnTiempo = metaEnTiempo;
            this.metaResolucion = metaResolucion;
            enTiempo = acumulado.enTiempo();
            resolucionPromedio = acumulado.resolucionPromedio();
            estadoEnTiempo = semaforo(IndicadorSla.INCIDENCIAS_EN_TIEMPO, enTiempo, metaEnTiempo);
            estadoResolucion = semaforo(IndicadorSla.TIEMPO_RESOLUCION, resolucionPromedio, metaResolucion);
        }

        public Integer getIdUsuario() {
            return idUsuario;
        }

        public String getNombre() {
            return nombre;
        }

        public long getAsignadas() {
            return acumulado.incidencias;
        }

        public long getResueltas() {
            return acumulado.resueltas;
        }

        public long getPendientes() {
            return acumulado.incidencias - acumulado.resueltas;
        }

        public long getDentroSla() {
            return acumulado.dentro;
        }

        /** Resueltas tarde + pendientes que ya rebasaron el límite. */
        public long getFueraSla() {
            return acumulado.fuera;
        }

        public long getEnPlazo() {
            return acumulado.enPlazo;
        }

        public long getSinMeta() {
            return acumulado.sinMeta;
        }

        public Double getEnTiempo() {
            return enTiempo;
        }

        public Double getMetaEnTiempo() {
            return metaEnTiempo;
        }

        public String getEstadoEnTiempo() {
            return estadoEnTiempo;
        }

        public String getEtiquetaEnTiempo() {
            return etiquetaSemaforo(estadoEnTiempo);
        }

        public Double getResolucionPromedio() {
            return resolucionPromedio;
        }

        public Double getMetaResolucion() {
            return metaResolucion;
        }

        public String getEstadoResolucion() {
            return estadoResolucion;
        }

        public String getEtiquetaResolucion() {
            return etiquetaSemaforo(estadoResolucion);
        }
    }

    public static final class FilaEquipo implements Serializable {

        private static final long serialVersionUID = 1L;
        Integer idEquipo;
        String hostname;
        String unidad;
        String region;
        String estadoConexion;
        long esperadoMs;
        long cubiertoMs;
        Double disponibilidad;
        Double horasFuera;
        long desconexionesAbruptas;
        Double meta;
        String estado;

        public Integer getIdEquipo() {
            return idEquipo;
        }

        public String getHostname() {
            return hostname;
        }

        public String getUnidad() {
            return unidad;
        }

        public String getRegion() {
            return region == null ? "—" : region;
        }

        public String getEstadoConexion() {
            return estadoConexion;
        }

        public Double getDisponibilidad() {
            return disponibilidad;
        }

        public Double getHorasFuera() {
            return horasFuera;
        }

        public Double getHorasMonitoreadas() {
            return redondear(esperadoMs / (double) HORA_MS);
        }

        public long getDesconexionesAbruptas() {
            return desconexionesAbruptas;
        }

        public Double getMeta() {
            return meta;
        }

        public String getEstado() {
            return estado;
        }

        public String getEtiquetaEstado() {
            return etiquetaSemaforo(estado);
        }
    }

    public static final class FilaIncidencia implements Serializable {

        private static final long serialVersionUID = 1L;
        String folio;
        String hostname;
        String unidad;
        String prioridad;
        String estado;
        String origen;
        Date fechaRegistro;
        Date fechaResolucion;
        boolean resuelta;
        Double horasResolucion;
        Double limiteHoras;
        String sla;
        Integer idTecnico;
        String tecnico;

        public String getFolio() {
            return folio;
        }

        public String getHostname() {
            return hostname;
        }

        public String getUnidad() {
            return unidad;
        }

        public String getPrioridad() {
            return prioridad;
        }

        public String getEstado() {
            return estado;
        }

        public String getOrigen() {
            return origen;
        }

        public Date getFechaRegistro() {
            return fechaRegistro;
        }

        public Date getFechaResolucion() {
            return fechaResolucion;
        }

        public boolean isResuelta() {
            return resuelta;
        }

        public Double getHorasResolucion() {
            return horasResolucion;
        }

        public Double getLimiteHoras() {
            return limiteHoras;
        }

        public String getSla() {
            return sla;
        }

        public String getTecnico() {
            return tecnico;
        }

        /** Clase CSS del estado SLA. */
        public String getClaseSla() {
            return switch (sla) {
                case SLA_DENTRO -> CUMPLE;
                case SLA_FUERA, SLA_VENCIDA -> NO_CUMPLE;
                case SLA_EN_PLAZO -> CERCA;
                default -> SIN_META;
            };
        }
    }
}
