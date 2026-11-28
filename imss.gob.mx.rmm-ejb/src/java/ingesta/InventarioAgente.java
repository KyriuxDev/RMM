package ingesta;

import java.util.ArrayList;
import java.util.List;

/** Inventario automático (HU-8): hardware, software instalado y periféricos; y seguridad (HU-4). */
public class InventarioAgente {
    public String mac;
    public List<SoftwareAgente> software = new ArrayList<>();
    public List<PerifericoAgente> perifericos = new ArrayList<>();
    /** Puede venir null (agentes anteriores a HU-4). */
    public SeguridadAgente seguridad;
    /** HU-8: hardware y SO actuales; null en agentes anteriores a la versión 1.1.0. */
    public HardwareAgente hardware;
}
