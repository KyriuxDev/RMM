/*
 * Administración → Ubicación de unidades: mapa para elegir el punto de una unidad.
 *   - Clic en el mapa o arrastrar el marcador = llena Latitud y Longitud.
 *   - Escribir Latitud y Longitud = mueve el marcador.
 *   - Las demás unidades con ubicación se ven como puntos grises de referencia.
 *
 * Campos: p:inputNumber con widgetVar "wLatitud" y "wLongitud".
 * Datos:  <div id="datosUbicacion" data-unidades="[{id,nombre,lat,lng}]" data-seleccionada="id">
 * Requiere Leaflet 1.9 (se carga en la página).
 */
window.RMM = window.RMM || {};

(function () {
    var mapa = null, marcador = null, referencias = null;

    function campo(widget) {
        try { return PF(widget); } catch (e) { return null; }
    }

    function leer(widget) {
        var w = campo(widget);
        if (!w) { return null; }
        var v = w.getValue();
        return (v === '' || v === null || isNaN(Number(v))) ? null : Number(v);
    }

    function escribir(widget, valor) {
        var w = campo(widget);
        if (w) { w.setValue(Number(valor.toFixed(6))); }
    }

    function esc(s) {
        return String(s).replace(/[&<>"']/g, function (c) {
            return {'&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'}[c];
        });
    }

    /** Pone el marcador en (lat, lng) y escribe los campos. */
    function poner(latlng, moverMapa) {
        if (!marcador) {
            marcador = L.marker(latlng, {draggable: true, autoPan: true}).addTo(mapa);
            marcador.on('dragend', function () { poner(marcador.getLatLng(), false); });
        } else {
            marcador.setLatLng(latlng);
        }
        escribir('wLatitud', latlng.lat);
        escribir('wLongitud', latlng.lng);
        if (moverMapa) {
            mapa.setView(latlng, Math.max(mapa.getZoom(), 14));
        }
    }

    RMM.ubicacionIniciar = function (idDiv) {
        if (mapa || typeof L === 'undefined' || !document.getElementById(idDiv)) {
            return;
        }
        mapa = L.map(idDiv).setView([17.06, -96.72], 8);
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
            maxZoom: 19, attribution: '© OpenStreetMap'
        }).addTo(mapa);
        referencias = L.layerGroup().addTo(mapa);
        mapa.on('click', function (e) {
            if (!document.getElementById('datosUbicacion').getAttribute('data-seleccionada')) {
                return;   // primero hay que elegir la unidad
            }
            poner(e.latlng, false);
        });
        RMM.ubicacionSincronizar();
    };

    /** Después de cada actualización del formulario: referencias y marcador según los campos. */
    RMM.ubicacionSincronizar = function () {
        if (!mapa) {
            return;
        }
        var datos = document.getElementById('datosUbicacion');
        var sel = datos.getAttribute('data-seleccionada');
        var unidades = JSON.parse(datos.getAttribute('data-unidades') || '[]');

        referencias.clearLayers();
        unidades.forEach(function (u) {
            if (String(u.id) === sel) { return; }
            L.circleMarker([u.lat, u.lng], {
                radius: 5, color: '#FFFFFF', weight: 1, fillColor: '#6B7C8C', fillOpacity: 0.85
            }).bindTooltip(esc(u.nombre)).addTo(referencias);
        });

        mapa.getContainer().classList.toggle('sin-unidad', !sel);

        var lat = leer('wLatitud'), lng = leer('wLongitud');
        if (sel && lat !== null && lng !== null) {
            var p = L.latLng(lat, lng);
            if (!marcador) {
                marcador = L.marker(p, {draggable: true, autoPan: true}).addTo(mapa);
                marcador.on('dragend', function () { poner(marcador.getLatLng(), false); });
            } else {
                marcador.setLatLng(p);
            }
            mapa.setView(p, Math.max(mapa.getZoom(), 14));
        } else if (marcador) {
            mapa.removeLayer(marcador);
            marcador = null;
        }
    };

    /** Al escribir en Latitud / Longitud: mueve el marcador si las dos son números. */
    RMM.ubicacionCampos = function () {
        var lat = leer('wLatitud'), lng = leer('wLongitud');
        if (mapa && lat !== null && lng !== null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
            var p = L.latLng(lat, lng);
            if (!marcador) {
                marcador = L.marker(p, {draggable: true, autoPan: true}).addTo(mapa);
                marcador.on('dragend', function () { poner(marcador.getLatLng(), false); });
            } else {
                marcador.setLatLng(p);
            }
            mapa.panTo(p);
        }
    };
})();
