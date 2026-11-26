-- RF-05 Reporte de operacion por hora (UTC).
--  * generate_series: incluye las horas sin pacientes (filas en cero).
--  * Subconsulta correlacionada: primera entrada a EN_CONSULTA tomada de la auditoria (fuente de verdad).
--  * Window functions: ROW_NUMBER() y COUNT() OVER (PARTITION BY hora) para el p95 por rango mas cercano
--    (nearest-rank: el valor en la posicion ceil(0.95 * n) de las esperas ordenadas).
--  * Agregados con FILTER: conteo por nivel y p95.
WITH horas AS (
    SELECT gs AS hora
      FROM generate_series(
               date_trunc('hour', CAST(:desde AS timestamptz) AT TIME ZONE 'UTC'),
               (CAST(:hasta AS timestamptz) AT TIME ZONE 'UTC') - INTERVAL '1 microsecond',
               INTERVAL '1 hour') AS gs
),
registros AS (
    SELECT p.id,
           p.nivel,
           date_trunc('hour', p.fecha_registro AT TIME ZONE 'UTC') AS hora,
           EXTRACT(EPOCH FROM (
               (SELECT MIN(a.ocurrido_en)
                  FROM auditoria a
                 WHERE a.paciente_id = p.id
                   AND a.estado_nuevo = 'EN_CONSULTA')
               - p.fecha_registro)) / 60.0 AS espera_min
      FROM pacientes p
     WHERE p.fecha_registro >= CAST(:desde AS timestamptz)
       AND p.fecha_registro <  CAST(:hasta AS timestamptz)
),
rankeados AS (
    SELECT r.*,
           ROW_NUMBER() OVER (PARTITION BY r.hora ORDER BY r.espera_min ASC NULLS LAST) AS posicion,
           COUNT(r.espera_min) OVER (PARTITION BY r.hora)                               AS atendidos_hora
      FROM registros r
)
SELECT h.hora AT TIME ZONE 'UTC'                                       AS hora,
       COUNT(k.id)                                                     AS total,
       COUNT(k.id) FILTER (WHERE k.nivel = 'CRITICO')                  AS critico,
       COUNT(k.id) FILTER (WHERE k.nivel = 'URGENTE')                  AS urgente,
       COUNT(k.id) FILTER (WHERE k.nivel = 'URGENTE_2')                AS urgente_2,
       COUNT(k.id) FILTER (WHERE k.nivel = 'NO_URGENTE')               AS no_urgente,
       COUNT(k.id) FILTER (WHERE k.nivel = 'NO_URGENTE_2')             AS no_urgente_2,
       COUNT(k.espera_min)                                             AS atendidos,
       ROUND(AVG(k.espera_min)::numeric, 2)                            AS espera_promedio_min,
       ROUND((MIN(k.espera_min)
                FILTER (WHERE k.posicion >= CEIL(0.95 * k.atendidos_hora)))::numeric, 2) AS espera_p95_min
  FROM horas h
  LEFT JOIN rankeados k ON k.hora = h.hora
 GROUP BY h.hora
 ORDER BY h.hora
