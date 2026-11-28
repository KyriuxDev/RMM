/*
 * Geomapa de la Vista general: un círculo por unidad.
 *   - Fondo OpenStreetMap aclarado con CSS para que resalten los colores de estado.
 *   - Tamaño: según cuántos equipos tiene; el número de equipos va dentro.
 *   - Color: disponibilidad (mismos cortes que la barra de la tabla):
 *       >= 90 % verde, >= 70 % ámbar, < 70 % rojo.
 *   - Unidades que caen casi en el mismo punto (varias en la ciudad de Oaxaca)
 *     se acomodan en anillo alrededor de su punto, con una línea que las une;
 *     se recalcula al acercar o alejar.
 *   - Clic: cifras de la unidad y enlace a su inventario.
 *
 * Datos: <div id="datosMapa" data-unidades="[...json...]" data-enlace="url?unidad=">
 * Coordenadas: columnas latitud / longitud de unidad_homologada.
 * Requiere Leaflet 1.9 (se carga en la página).
 */
window.RMM = window.RMM || {};

(function () {
    var capa = null;
    var unidades = [];
    var enlace = null;

    function color(disp) {
        return disp >= 90 ? '#1F7A45' : (disp >= 70 ? '#B87700' : '#C80000');
    }

    /** Diámetro en px según el número de equipos. */
    function diametro(total) {
        return Math.round(Math.min(56, 22 + 5 * Math.sqrt(total)));
    }

    function esc(s) {
        return String(s).replace(/[&<>"']/g, function (c) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c];
        });
    }

    function popup(u) {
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

    function icono(u) {
        var d = diametro(u.total);
        return L.divIcon({
            className: 'marca-unidad',
            iconSize: [d, d],
            iconAnchor: [d / 2, d / 2],
            popupAnchor: [0, -d / 2],
            html: '<span style="width:' + d + 'px;height:' + d + 'px;line-height:' + (d - 4) + 'px;'
                    + 'background:' + color(u.disponibilidad) + ';font-size:' + (d >= 34 ? 13 : 11) + 'px">'
                    + u.total + '</span>'
        });
    }

    /**
     * Agrupa las unidades cuyos círculos se enciman a este zoom y reparte
     * cada grupo en un anillo alrededor de su centro. Devuelve, por unidad,
     * el punto donde dibujarla y el punto real (para la línea guía).
     */
    function acomodar() {
        var m = window.mapa;
        var pts = unidades.map(function (u) {
            return {u: u, p: m.latLngToLayerPoint([u.lat, u.lng]), r: diametro(u.total) / 2, grupo: null};
        });
        var grupos = [];
        pts.forEach(function (a) {
            if (a.grupo) {
                return;
            }
            a.grupo = [a];
            grupos.push(a.grupo);
            // Une todo lo que se encime con algún miembro del grupo
            for (var k = 0; k < a.grupo.length; k++) {
                var x = a.grupo[k];
                pts.forEach(function (b) {
                    if (!b.grupo && x.p.distanceTo(b.p) < x.r + b.r + 2) {
                        b.grupo = a.grupo;
                        a.grupo.push(b);
                    }
                });
            }
        });
        var res = [];
        grupos.forEach(function (g) {
            if (g.length === 1) {
                res.push({u: g[0].u, dibujo: [g[0].u.lat, g[0].u.lng], real: null});
                return;
            }
            var cx = 0, cy = 0, rmax = 0;
            g.forEach(function (x) { cx += x.p.x; cy += x.p.y; rmax = Math.max(rmax, x.r); });
            cx /= g.length;
            cy /= g.length;
            // Radio del anillo: que quepan los círculos uno junto a otro
            var anillo = Math.max(rmax * 1.6, (g.length * (2 * rmax + 4)) / (2 * Math.PI));
            g.sort(function (a, b) { return a.u.nombre < b.u.nombre ? -1 : 1; });
            g.forEach(function (x, i) {
                var ang = -Math.PI / 2 + 2 * Math.PI * i / g.length;
                var p = L.point(cx + anillo * Math.cos(ang), cy + anillo * Math.sin(ang));
                res.push({u: x.u, dibujo: m.layerPointToLatLng(p), real: [x.u.lat, x.u.lng]});
            });
        });
        return res;
    }

    function dibujar() {
        if (!capa) {
            return;
        }
        capa.clearLayers();
        var lugares = acomodar();
        lugares.forEach(function (r) {
            if (r.real) {
                L.polyline([r.real, r.dibujo], {color: '#5C6F7B', weight: 1, opacity: 0.7, interactive: false}).addTo(capa);
                L.circleMarker(r.real, {radius: 3, color: '#5C6F7B', weight: 1, fillColor: '#5C6F7B',
                    fillOpacity: 1, interactive: false}).addTo(capa);
            }
        });
        // Las grandes primero, para que las chicas queden encima y se puedan picar
        lugares.sort(function (a, b) { return b.u.total - a.u.total; }).forEach(function (r, i) {
            L.marker(r.dibujo, {icon: icono(r.u), zIndexOffset: i, keyboard: true, title: r.u.nombre})
                    .bindPopup(popup(r.u))
                    .bindTooltip(esc(r.u.nombre) + ' · ' + r.u.total + ' equipos', {direction: 'top'})
                    .addTo(capa);
        });
    }

    /** Crea el mapa una sola vez (window.mapa lo usa también el menú al encogerse). */
    RMM.iniciarMapa = function (idDiv) {
        if (window.mapa || typeof L === 'undefined' || !document.getElementById(idDiv)) {
            return;
        }
        window.mapa = L.map(idDiv).setView([17.06, -96.72], 8);
        // Mosaicos de OpenStreetMap (sin llave); el tono claro se da con CSS (.mapa-contenedor .leaflet-tile-pane)
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
            maxZoom: 18, attribution: '© OpenStreetMap'
        }).addTo(window.mapa);

        var leyenda = L.control({position: 'bottomright'});
        leyenda.onAdd = function () {
            var d = L.DomUtil.create('div', 'leyenda-mapa');
            d.innerHTML = '<strong>Disponibilidad</strong>'
                    + '<div><span class="punto" style="background:#1F7A45"></span>90 % o más</div>'
                    + '<div><span class="punto" style="background:#B87700"></span>70 a 89 %</div>'
                    + '<div><span class="punto" style="background:#C80000"></span>menos de 70 %</div>'
                    + '<div class="tenue">Número = equipos de la unidad</div>';
            return d;
        };
        leyenda.addTo(window.mapa);
        window.mapa.on('zoomend', dibujar);
    };

    /** Dibuja (o vuelve a dibujar tras "Actualizar") las unidades. */
    RMM.mapaUnidades = function () {
        var datos = document.getElementById('datosMapa');
        if (!window.mapa || !datos) {
            return;
        }
        unidades = JSON.parse(datos.getAttribute('data-unidades') || '[]');
        enlace = datos.getAttribute('data-enlace');
        var primeraVez = capa === null;
        if (!capa) {
            capa = L.featureGroup().addTo(window.mapa);
        }
        if (primeraVez && unidades.length) {
            var b = L.latLngBounds(unidades.map(function (u) { return [u.lat, u.lng]; }));
            window.mapa.fitBounds(b.pad(0.3), {maxZoom: 12, animate: false});
        }
        dibujar();
    };
})();
