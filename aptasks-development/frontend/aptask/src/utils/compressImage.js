export const MAX_SIDE = 1280;
export const MAX_PHOTO_BYTES = 2 * 1024 * 1024;

// Mensagem pensada para ser mostrada ao morador.
export class PhotoError extends Error {}

// Mantém a proporção e nunca amplia.
export function fitWithin(width, height, maxSide = MAX_SIDE) {
  const scale = Math.min(1, maxSide / Math.max(width, height));
  return { width: Math.round(width * scale), height: Math.round(height * scale) };
}

function loadImage(url) {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => resolve(image);
    image.onerror = () => reject(new PhotoError("Não foi possível abrir essa foto. Use uma imagem JPG ou PNG."));
    image.src = url;
  });
}

// Redimensiona e converte para JPEG. Redesenhar no canvas também descarta o EXIF (inclusive a localização).
export async function compressImage(file) {
  const url = URL.createObjectURL(file);
  try {
    const image = await loadImage(url);
    const { width, height } = fitWithin(image.naturalWidth, image.naturalHeight);
    const canvas = document.createElement("canvas");
    canvas.width = width;
    canvas.height = height;
    const context = canvas.getContext("2d");
    // JPEG não tem transparência: sem o fundo, áreas transparentes ficariam pretas.
    context.fillStyle = "#ffffff";
    context.fillRect(0, 0, width, height);
    context.drawImage(image, 0, 0, width, height);
    const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/jpeg", 0.8));
    if (!blob || blob.size > MAX_PHOTO_BYTES) {
      throw new PhotoError("Não foi possível reduzir essa foto para até 2 MB. Escolha outra.");
    }
    return blob;
  } finally {
    URL.revokeObjectURL(url);
  }
}
