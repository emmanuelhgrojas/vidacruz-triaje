-- Proyeccion idempotente del estado de urgencias (RF-04 parte B).
-- KEYS[1] hash pacienteId -> "version|nivel|activo|escaladoEnEspera"
-- KEYS[2] hash nivel -> pacientes activos
-- KEYS[3] hash nivel -> pacientes escalados aun en espera
-- ARGV: pacienteId, version, nivel, activo (1/0), escaladoEnEspera (1/0)
-- Devuelve 1 si aplico el evento, 0 si era duplicado o mas antiguo que el estado conocido.
local actual = redis.call('HGET', KEYS[1], ARGV[1])
local nuevaVersion = tonumber(ARGV[2])
if actual then
  local version, nivel, activo, escalado = string.match(actual, '^(%d+)|([^|]+)|(%d)|(%d)$')
  if version and tonumber(version) >= nuevaVersion then
    return 0
  end
  if activo == '1' then
    redis.call('HINCRBY', KEYS[2], nivel, -1)
  end
  if escalado == '1' then
    redis.call('HINCRBY', KEYS[3], nivel, -1)
  end
end
if ARGV[4] == '1' then
  redis.call('HINCRBY', KEYS[2], ARGV[3], 1)
end
if ARGV[5] == '1' then
  redis.call('HINCRBY', KEYS[3], ARGV[3], 1)
end
redis.call('HSET', KEYS[1], ARGV[1], ARGV[2] .. '|' .. ARGV[3] .. '|' .. ARGV[4] .. '|' .. ARGV[5])
return 1
