/*
 * Mapa base de Oaxaca sin internet (Geomapa de Tableros y mapa de Administración → Unidades).
 *
 * Dibuja los límites del estado y de sus 570 municipios (Marco Geoestadístico de INEGI,
 * simplificado) desde resources/mapas/. Si hay internet, encima se ven los mosaicos de
 * OpenStreetMap; si no cargan, el mapa queda con los límites sobre fondo claro y sigue
 * funcionando igual (marcadores, zoom, clic para ubicar).
 */
var RMM = window.RMM || {};
window.RMM = RMM;

(function () {
    'use strict';

    /** Ruta de la aplicación (/imss.gob.mx.rmm-war) para pedir los archivos del mapa. */
    function contexto() {
        var partes = window.location.pathname.split('/');
        return partes.length > 1 ? '/' + partes[1] : '';
    }

    function cargar(url, listo) {
        var x = new XMLHttpRequest();
        x.open('GET', url, true);
        x.onload = function () {
            if (x.status >= 200 && x.status < 300) {
                try { listo(JSON.parse(x.responseText)); } catch (e) { /* archivo dañado: sin límites */ }
            }
        };
        x.send();
    }

    /**
     * Agrega al mapa los mosaicos de OpenStreetMap (si hay red) y los límites de Oaxaca.
     * maxZoom: el zoom máximo que usaba cada mapa.
     */
    RMM.mapaBase = function (mapa, maxZoom) {
        var base = contexto() + '/resources/mapas/';
        var municipios = null;
        var sinRed = false;

        mapa.getContainer().style.background = '#E9EEF2';   // fuera de Oaxaca, sin mosaicos

        var mosaicos = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
            maxZoom: maxZoom || 18, attribution: '© OpenStreetMap'
        });
        // Sin internet los mosaicos fallan: se quitan y se rellena el estado de blanco
        mosaicos.on('tileerror', function () {
            if (sinRed) {
                return;
            }
            sinRed = true;
            mapa.removeLayer(mosaicos);
            municipios.setStyle({color: '#AEB9C3', weight: 0.6, fillColor: '#FFFFFF', fillOpacity: 1});
        });
        mosaicos.addTo(mapa);

        // Panel propio entre los mosaicos (200) y los marcadores de las unidades (400)
        if (!mapa.getPane('limites')) {
            mapa.createPane('limites').style.zIndex = 350;
        }
        municipios = L.geoJSON(null, {
            pane: 'limites', interactive: false, attribution: 'L\u00edmites: INEGI',
            style: function () {
                return {color: '#AEB9C3', weight: 0.6, fillColor: '#FFFFFF', fillOpacity: sinRed ? 1 : 0};
            }
        }).addTo(mapa);
        var estado = L.geoJSON(null, {
            pane: 'limites', interactive: false,
            style: {color: '#5C6F7B', weight: 1.6, fill: false}
        }).addTo(mapa);
        cargar(base + 'oaxaca-municipios.json', function (datos) { municipios.addData(datos); });
        cargar(base + 'oaxaca-estado.json', function (datos) { estado.addData(datos); });
    };
})();
