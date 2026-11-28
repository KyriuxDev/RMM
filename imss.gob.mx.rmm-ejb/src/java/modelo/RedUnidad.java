package modelo;

import jakarta.persistence.Basic;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;

/**
 * Red de una unidad (tabla de IPs del OOAD): los 3 primeros octetos de la IP
 * de un equipo indican a qué unidad pertenece. Al registrarse un equipo, el
 * servidor le asigna el área de su red (IngestaBean).
 *
 * Ejemplo: red "11.113.21", clave "HGZ01_1329", área de HGZ 1 OAXACA.
 *
 * @author kyriux
 */
@Entity
@Table(name = "red_unidad")
public class RedUnidad implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Primeros 3 octetos, sin punto final: "11.113.21". */
    @Id
    @Basic(optional = false)
    @NotNull
    @Size(min = 5, max = 20)
    @Column(name = "red")
    private String red;

    /** Clave de la tabla de IPs: "HGZ01_1329". */
    @Size(max = 40)
    @Column(name = "clave")
    private String clave;

    /** Área que se asigna a los equipos de esta red (null = la unidad no está en el catálogo). */
    @JoinColumn(name = "id_area", referencedColumnName = "id_area")
    @ManyToOne
    private Area idArea;

    public RedUnidad() {
    }

    public String getRed() {
        return red;
    }

    public void setRed(String red) {
        this.red = red;
    }

    public String getClave() {
        return clave;
    }

    public void setClave(String clave) {
        this.clave = clave;
    }

    public Area getIdArea() {
        return idArea;
    }

    public void setIdArea(Area idArea) {
        this.idArea = idArea;
    }

    @Override
    public int hashCode() {
        return red == null ? 0 : red.hashCode();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RedUnidad r && red != null && red.equals(r.red);
    }

    @Override
    public String toString() {
        return "modelo.RedUnidad[ red=" + red + " ]";
    }
}
