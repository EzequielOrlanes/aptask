// Sem dependência do axios, para componentes montarem URLs de arquivos.
// REACT_APP_API_URL é gravada no build; sem ela, usa o backend no Render.
export const API_BASE_URL = process.env.REACT_APP_API_URL || "https://apptasks-e6oh.onrender.com";

// GET /fines/{id}/photo -> imagem anexada à multa
export const finePhotoUrl = fineId =>
  `${API_BASE_URL.replace(/\/+$/, "")}/fines/${encodeURIComponent(fineId)}/photo`;
