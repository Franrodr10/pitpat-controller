// Devuelve a la app el código de un solo uso que trae la vuelta del banco. No lo guarda ni lo envía a ningún sitio,
// y sin la clave que está en el móvil no sirve para nada.
const datos = new URLSearchParams(location.search);
if (datos.has("code") || datos.has("error")) {
  const limpio = new URLSearchParams();
  for (const campo of ["code", "state", "error", "error_description"]) if (datos.has(campo)) limpio.set(campo, datos.get(campo));
  const app = `intent://vuelta?${limpio}#Intent;scheme=gastosfran;package=io.github.franrodr10.gastos;end`;
  if (!datos.has("code")) {
    document.getElementById("titulo").textContent = "No se ha dado el permiso";
    document.getElementById("texto").textContent = "El banco no ha completado la autorización. Vuelve a la app y prueba otra vez.";
  }
  document.getElementById("volver").href = app;
  document.getElementById("copiar").addEventListener("click", async (suceso) => {
    await navigator.clipboard.writeText(location.href);
    suceso.target.textContent = "Dirección copiada";
  });
  document.getElementById("vacia").hidden = true;
  document.getElementById("lista").hidden = false;
  if (/Android/.test(navigator.userAgent)) location.href = app;
}
