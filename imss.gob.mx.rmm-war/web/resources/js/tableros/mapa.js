/*
 * Geomapa de la Vista general: un círculo por unidad.
 *   - Tamaño: según cuántos equipos tiene.
 *   - Color: disponibilidad (mismos cortes que la barra de la tabla):
 *       >= 90 % verde, >= 70 % ámbar, < 70 % rojo.
 *   - Clic: cifras de la unidad y enlace a su inventario.
 *
 * Datos: <div id="datosMapa" data-unidades="[...json...]" data-enlace="url?unidad=">
 * Coordenadas: columnas latitud / longitud de unidad_homologada.
 * Requiere Leaflet 1.9 (se carga en la página).
 */
window.RMM = window.RMM || {};

(function () {
    var capa = null;
    var leyenda = null;

    function color(disp) {
        return disp >= 90 ? '#1F7A45' : (disp >= 70 ? '#D38B00' : '#C80000');
    }

    function radio(total) {
        return Math.min(30, 7 + 3 * Math.sqrt(total));
    }

    function esc(s) {
        return String(s).replace(/[&<>"']/g, function (c) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c];
        });
    }

    function popup(u, enlace) {
        return '<div class="popup-unidad">'
                + '<strong>' + esc(u.nombre) + '</strong>'
                + '<div class="tenue">' + u.total + ' equipos · disponibilidad ' + u.disponibilidad + ' %</div>'
                + '<table>'
                + '<tr><td><span class="punto" style="background:#1F7A45"></span>En línea</td><td>' + u.enLinea + '</td></tr>'
                + '<tr><td><span class="punto" style="background:#E6A817"></span>Con alerta</td><td>' + u.conAlerta + '</td></tr>'
                + '<tr><td><span class="punto" style="background:#9AA6B2"></span>Sin conexión</td><td>' + u.sinConexion + '</td></tr>'
                + '</table>'
                + (enlace ? '<a href="' + enlace + u.id + '">Ver equipos de la unidad</a>' : '')
                + '</div>';
    }

    /** Crea el mapa una sola vez (window.mapa lo usa también el menú al encogerse). */
    RMM.iniciarMapa = function (idDiv) {
        if (window.mapa || typeof L === 'undefined' || !document.getElementById(idDiv)) {
            return;
        }
        window.mapa = L.map(idDiv).setView([17.06, -96.72], 8);
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
            maxZoom: 18, attribution: '© OpenStreetMap'
        }).addTo(window.mapa);

        leyenda = L.control({position: 'bottomright'});
        leyenda.onAdd = function () {
            var d = L.DomUtil.create('div', 'leyenda-mapa');
            d.innerHTML = '<strong>Disponibilidad</strong>'
                    + '<div><span class="punto" style="background:#1F7A45"></span>90 % o más</div>'
                    + '<div><span class="punto" style="background:#D38B00"></span>70 a 89 %</div>'
                    + '<div><span class="punto" style="background:#C80000"></span>menos de 70 %</div>'
                    + '<div class="tenue">Tamaño = número de equipos</div>';
            return d;
        };
        leyenda.addTo(window.mapa);
    };

    /** Dibuja (o vuelve a dibujar tras "Actualizar") los círculos de las unidades. */
    RMM.mapaUnidades = function () {
        var datos = document.getElementById('datosMapa');
        if (!window.mapa || !datos) {
            return;
        }
        var unidades = JSON.parse(datos.getAttribute('data-unidades') || '[]');
        var enlace = datos.getAttribute('data-enlace');
        var primeraVez = capa === null;
        if (capa) {
            capa.clearLayers();
        } else {
            capa = L.featureGroup().addTo(window.mapa);
        }
        // Las grandes primero, para que las chicas queden encima y se puedan picar
        unidades.sort(function (a, b) { return b.total - a.total; });
        unidades.forEach(function (u) {
            L.circleMarker([u.lat, u.lng], {
                radius: radio(u.total),
                color: '#FFFFFF', weight: 2,
                fillColor: color(u.disponibilidad), fillOpacity: 0.85
            }).bindPopup(popup(u, enlace))
              .bindTooltip(esc(u.nombre) + ' · ' + u.total + ' equipos')
              .addTo(capa);
        });
        if (primeraVez && unidades.length) {
            window.mapa.fitBounds(capa.getBounds().pad(0.3), {maxZoom: 13});
        }
    };
})();
