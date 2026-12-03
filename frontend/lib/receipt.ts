/** Reads a receipt photo or PDF. Large photos are scaled down to 1600 px so they upload quickly on mobile data. */
export async function readReceipt(file: File): Promise<{ name: string; type: string; base64: string }> {
  if (file.type === "application/pdf") {
    if (file.size > 1_500_000) throw new Error("The PDF is larger than 1.5 MB.");
    return { name: file.name, type: file.type, base64: await toBase64(file) };
  }
  if (!file.type.startsWith("image/")) throw new Error("Attach a photo or a PDF of the receipt.");
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.round(bitmap.width * scale);
  canvas.height = Math.round(bitmap.height * scale);
  canvas.getContext("2d")!.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  const blob: Blob = await new Promise((res, rej) => canvas.toBlob((b) => (b ? res(b) : rej(new Error("Could not read the photo."))), "image/jpeg", 0.82));
  return { name: file.name.replace(/\.[^.]+$/, "") + ".jpg", type: "image/jpeg", base64: await toBase64(blob) };
}

function toBase64(b: Blob): Promise<string> {
  return new Promise((res, rej) => {
    const r = new FileReader();
    r.onload = () => res(String(r.result).split(",")[1]);
    r.onerror = () => rej(new Error("Could not read the file."));
    r.readAsDataURL(b);
  });
}
