/*
 * Reportes → Disponibilidad, SLA e incidencias (HU-13): gráficas de la pantalla.
 * Son las mismas que el PDF y el Excel (reportes/GraficasReporte.java), con hover.
 *
 *   RMM.graficaDisponibilidad('id'): una barra por unidad, color según su semáforo
 *     contra la meta, y una marca vertical en la meta de cada unidad.
 *   RMM.graficaTecnicos('id'): incidencias por técnico apiladas por estado del SLA
 *     (Dentro / En plazo / Fuera / Sin meta), con el número dentro del tramo si cabe.
 *
 * Datos: <canvas id="x" data-datos="#{json}"></canvas> (ReportesController).
 * El color nunca va solo: leyenda, número en la barra y la tabla de la pestaña.
 * Requiere Chart.js 4 (se carga en la página).
 */
window.RMM = window.RMM || {};

(function () {
    // Los mismos de reportes.css / GraficasReporte.java
    var ESTADO = {
        'cumple': {color: '#1F7A45', nombre: 'Cumple'},
        'cerca': {color: '#E6A817', nombre: 'Cerca de la meta'},
        'no-cumple': {color: '#C42B2B', nombre: 'No cumple'},
        'sin-meta': {color: '#9AA6B2', nombre: 'Sin meta'}
    };
    var TEXTO = '#1A2433', TEXTO_SEC = '#5C6F7B', REJILLA = '#EEF1F4', EJE = '#D6DCE2';
    var graficas = {};

    function datos(id) {
        var c = document.getElementById(id);
        if (!c || typeof Chart === 'undefined') {
            return null;
        }
        if (graficas[id]) {                       // al regenerar por AJAX
            graficas[id].destroy();
        }
        return {canvas: c, d: JSON.parse(c.getAttribute('data-datos') || '{}')};
    }

    function alto(canvas, n) {
        canvas.parentNode.style.height = Math.max(150, 30 * n + 80) + 'px';
    }

    function pct(v) {
        return v === null || v === undefined ? '—' : (Math.round(v * 10) / 10) + ' %';
    }

    var ejeY = {
        ticks: {color: TEXTO, font: {size: 12}, autoSkip: false},
        grid: {display: false}, border: {color: EJE}
    };

    function leyenda(items) {
        return {
            position: 'top', align: 'start',
            labels: {
                boxWidth: 12, boxHeight: 12, color: TEXTO, font: {size: 12},
                generateLabels: function () { return items; }
            },
            onClick: null
        };
    }

    // ------------------------------------------------------------------
    // Disponibilidad por unidad
    // ------------------------------------------------------------------

    // Marca de la meta: una raya vertical sobre cada barra
    var marcaMeta = {
        id: 'marcaMeta',
        afterDatasetsDraw: function (chart) {
            var metas = chart.data.datasets[0].metas, x = chart.scales.x, ctx = chart.ctx;
            ctx.save();
            ctx.strokeStyle = TEXTO;
            ctx.lineWidth = 2;
            chart.getDatasetMeta(0).data.forEach(function (barra, i) {
                if (metas[i] === null || metas[i] === undefined) {
                    return;
                }
                var mx = x.getPixelForValue(Math.min(100, metas[i]));
                ctx.beginPath();
                ctx.moveTo(mx, barra.y - barra.height / 2 - 4);
                ctx.lineTo(mx, barra.y + barra.height / 2 + 4);
                ctx.stroke();
            });
            ctx.restore();
        }
    };

    // Valor al final de la barra (o después de la meta, para no encimarse)
    var valorFinal = {
        id: 'valorFinal',
        afterDatasetsDraw: function (chart) {
            var ds = chart.data.datasets[0], x = chart.scales.x, ctx = chart.ctx;
            ctx.save();
            ctx.font = '600 11px Arial, sans-serif';
            ctx.fillStyle = TEXTO;
            ctx.textBaseline = 'middle';
            chart.getDatasetMeta(0).data.forEach(function (barra, i) {
                var fin = barra.x;
                if (ds.metas[i] !== null && ds.metas[i] !== undefined) {
                    fin = Math.max(fin, x.getPixelForValue(Math.min(100, ds.metas[i])) + 1);
                }
                ctx.fillText(pct(ds.data[i]), fin + 6, barra.y);
            });
            ctx.restore();
        }
    };

    RMM.graficaDisponibilidad = function (id) {
        var g = datos(id);
        if (!g) {
            return;
        }
        var d = g.d;
        alto(g.canvas, (d.labels || []).length);
        var items = Object.keys(ESTADO).map(function (k) {
            return {text: ESTADO[k].nombre, fillStyle: ESTADO[k].color, strokeStyle: ESTADO[k].color, lineWidth: 0};
        });
        items.push({text: 'Meta', fillStyle: TEXTO, strokeStyle: TEXTO, lineWidth: 0, pointStyle: 'line'});

        graficas[id] = new Chart(g.canvas, {
            type: 'bar',
            data: {
                labels: d.labels,
                datasets: [{
                    data: d.valores,
                    metas: d.metas,
                    estados: d.estados,
                    backgroundColor: d.estados.map(function (e) { return (ESTADO[e] || ESTADO['sin-meta']).color; }),
                    borderRadius: 4,
                    borderSkipped: 'start',
                    barThickness: 16
                }]
            },
            plugins: [marcaMeta, valorFinal],
            options: {
                indexAxis: 'y',
                maintainAspectRatio: false,
                animation: false,
                layout: {padding: {right: 52}},
                scales: {
                    x: {
                        min: 0, max: 100,
                        ticks: {callback: function (v) { return v + ' %'; }, color: TEXTO_SEC, font: {size: 11}},
                        grid: {color: REJILLA}, border: {display: false}
                    },
                    y: ejeY
                },
                plugins: {
                    legend: leyenda(items),
                    tooltip: {
                        callbacks: {
                            label: function (c) {
                                var i = c.dataIndex, ds = c.dataset;
                                var meta = ds.metas[i] === null ? 'sin meta' : pct(ds.metas[i]);
                                return ' ' + pct(c.parsed.x) + ' · meta ' + meta + ' · '
                                        + (ESTADO[ds.estados[i]] || ESTADO['sin-meta']).nombre;
                            },
                            afterLabel: function (c) {
                                return ' ' + d.equipos[c.dataIndex] + ' equipos';
                            }
                        }
                    }
                }
            }
        });
    };

    // ------------------------------------------------------------------
    // Incidencias por técnico
    // ------------------------------------------------------------------

    var SERIES = [
        {clave: 'dentro', nombre: 'Dentro del SLA', color: '#1F7A45', texto: '#FFFFFF'},
        {clave: 'enPlazo', nombre: 'En plazo', color: '#3A78B5', texto: '#FFFFFF'},
        {clave: 'fuera', nombre: 'Fuera del SLA', color: '#C42B2B', texto: '#FFFFFF'},
        {clave: 'sinMeta', nombre: 'Sin meta', color: '#9AA6B2', texto: '#1A2433'}
    ];

    // Número dentro de cada tramo si cabe; total al final de la barra
    var cifras = {
        id: 'cifrasTecnicos',
        afterDatasetsDraw: function (chart) {
            var ctx = chart.ctx;
            ctx.save();
            ctx.textAlign = 'center';
            ctx.textBaseline = 'middle';
            ctx.font = '600 11px Arial, sans-serif';
            var finales = [];
            chart.data.datasets.forEach(function (ds, k) {
                var meta = chart.getDatasetMeta(k);
                if (meta.hidden) {
                    return;
                }
                meta.data.forEach(function (barra, i) {
                    var n = ds.data[i];
                    finales[i] = Math.max(finales[i] || 0, barra.x);
                    if (!n || Math.abs(barra.x - barra.base) < 20) {
                        return;
                    }
                    ctx.fillStyle = ds.colorTexto;
                    ctx.fillText(String(n), barra.base + (barra.x - barra.base) / 2, barra.y);
                });
            });
            ctx.textAlign = 'left';
            ctx.fillStyle = TEXTO;
            var y0 = chart.getDatasetMeta(0).data;
            (chart.data.totales || []).forEach(function (t, i) {
                if (y0[i]) {
                    ctx.fillText(String(t), (finales[i] || 0) + 6, y0[i].y);
                }
            });
            ctx.restore();
        }
    };

    RMM.graficaTecnicos = function (id) {
        var g = datos(id);
        if (!g) {
            return;
        }
        var d = g.d;
        alto(g.canvas, (d.labels || []).length);
        var datasets = SERIES.map(function (s) {
            return {
                label: s.nombre,
                data: d[s.clave],
                backgroundColor: s.color,
                colorTexto: s.texto,
                borderColor: '#FFFFFF',               // 2 px entre tramos
                borderWidth: {left: 0, right: 2, top: 0, bottom: 0},
                borderSkipped: false,
                barThickness: 16
            };
        });
        graficas[id] = new Chart(g.canvas, {
            type: 'bar',
            data: {labels: d.labels, datasets: datasets, totales: d.totales},
            plugins: [cifras],
            options: {
                indexAxis: 'y',
                maintainAspectRatio: false,
                animation: false,
                layout: {padding: {right: 30}},
                scales: {
                    x: {
                        stacked: true, beginAtZero: true,
                        ticks: {precision: 0, color: TEXTO_SEC, font: {size: 11}},
                        grid: {color: REJILLA}, border: {display: false}
                    },
                    y: Object.assign({stacked: true}, ejeY)
                },
                plugins: {
                    legend: {
                        position: 'top', align: 'start',
                        labels: {boxWidth: 12, boxHeight: 12, color: TEXTO, font: {size: 12}}
                    },
                    tooltip: {
                        mode: 'index', intersect: false,
                        filter: function (c) { return c.parsed.x > 0; },
                        callbacks: {
                            title: function (items) {
                                var i = items[0].dataIndex;
                                return d.labels[i] + ' · ' + d.totales[i] + ' incidencias';
                            },
                            label: function (c) { return ' ' + c.dataset.label + ': ' + c.parsed.x; }
                        }
                    }
                }
            }
        });
    };
})();
