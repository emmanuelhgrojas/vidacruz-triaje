# ADR-0006 — Autenticación por API key

- **Estado:** aceptada

## Contexto
Se pide autenticación básica (JWT o API key). Los consumidores son aplicaciones internas (sistema de
recepción, tableros, herramientas del médico), no usuarios finales con login propio en este backend.

## Decisión
- Encabezado **`X-API-Key`** validado por un `AuthenticationWebFilter` de Spring Security WebFlux
  (stateless, sin sesión, sin CSRF), común a los tres servicios vía `platform-commons`.
- Claves por cliente: `APP_SECURITY_API_KEYS=cliente1:clave1,cliente2:clave2` (mínimo 16 caracteres),
  inyectadas por variable de entorno/Secret de Kubernetes. **No existen claves por defecto**: si faltan,
  el servicio no arranca.
- Comparación en **tiempo constante** (`MessageDigest.isEqual`).
- Públicos solo `/actuator/health/**`, `/actuator/info`, `/actuator/prometheus` (probes y scraping).
- Respuestas 401/403 en formato RFC 7807.

## Por qué no JWT (por ahora)
JWT aporta valor cuando hay un IdP y usuarios/roles. Para integración máquina-a-máquina interna, la API key
es más simple de operar. **Evolución natural:** Microsoft Entra ID (OAuth2 *client credentials* /
*resource server* de Spring Security) cuando se requieran roles (enfermería vs. medicina) — el cambio queda
encapsulado en `platform-commons`.
