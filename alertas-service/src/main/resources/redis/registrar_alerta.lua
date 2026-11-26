-- Registro idempotente de una alerta.
-- KEYS[1] = marca de procesado (alertas:procesado:<eventId>), KEYS[2] = lista de alertas recientes
-- ARGV[1] = json, ARGV[2] = ttl de la marca en segundos, ARGV[3] = tamano maximo del historial
if redis.call('SET', KEYS[1], '1', 'NX', 'EX', tonumber(ARGV[2])) then
  redis.call('LPUSH', KEYS[2], ARGV[1])
  redis.call('LTRIM', KEYS[2], 0, tonumber(ARGV[3]) - 1)
  return 1
end
return 0
