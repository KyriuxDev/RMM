package ingesta;

/**
 * HU-8: ficha de hardware y sistema operativo que el agente manda en cada
 * inventario (además del registro), para registrar los cambios sin reiniciarlo.
 */
public class HardwareAgente {
    public String nombreSo;
    public String versionSo;
    public String modeloCpu;
    public Integer nucleosCpu;
    public Integer hilosCpu;
    public Double totalRamGb;
    public String modeloPlacaBase;
    public Double capacidadDiscoGb;
}
