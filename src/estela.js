/*
 * El recorrido hecho y el auto de la repetición, dibujados por la placa de video adentro del mapa. Con una fuente del mapa
 * había que rehacer la línea entera en otro hilo por cada paso, y el auto llegaba tarde y a los saltos. Acá la línea se
 * carga una sola vez y en cada cuadro cambia un número: hasta qué km se anduvo.
 *
 * También el auto y la punta del recorrido del mapa en vivo.
 *
 * Todo son segmentos con las puntas redondas; el auto es uno de largo cero, y se hace con una lista vacía.
 */
const VERTICES = `#version 300 es
precision highp float;
in vec2 a, b; in vec2 km; in vec2 punta;
uniform mat4 M; uniform vec2 caja; uniform float radio, hasta;
out vec2 p; flat out vec2 pa, pb;
void main() {
  gl_Position = vec4(2., 2., 2., 1.); p = pa = pb = vec2(0.);
  if (km.x > hasta) return;
  vec4 A = M * vec4(a, 0., 1.), B = M * vec4(mix(a, b, clamp((hasta - km.x) / max(km.y - km.x, 1e-9), 0., 1.)), 0., 1.);
  // Lo que quedó detrás de la cámara no se puede proyectar: se corta justo adelante.
  float e = .02 * max(A.w, B.w); if (e <= 0.) return;
  if (A.w < e) A = mix(A, B, (e - A.w) / (B.w - A.w)); else if (B.w < e) B = mix(B, A, (e - B.w) / (A.w - B.w));
  pa = A.xy / A.w * caja; pb = B.xy / B.w * caja;
  vec2 d = pb - pa; float l = length(d); d = l > 1e-4 ? d / l : vec2(1., 0.);
  p = (punta.x < 0. ? pa : pb) + (d * punta.x + vec2(-d.y, d.x) * punta.y) * (radio + 1.);
  gl_Position = vec4(p / caja, 0., 1.);
}`, PIXELES = `#version 300 es
precision highp float;
in vec2 p; flat in vec2 pa, pb; uniform float radio; uniform vec4 color; out vec4 sale;
void main() { vec2 d = pb - pa, q = p - pa; float l = dot(d, d), t = l > 0. ? clamp(dot(q, d) / l, 0., 1.) : 0.; float f = color.a * clamp(radio + .5 - length(q - d * t), 0., 1.); sale = vec4(color.rgb * f, f); }`;
const PUNTAS = [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]], x = (lo) => (lo + 180) / 360, y = (la) => (1 - Math.log(Math.tan(Math.PI / 4 + (la * Math.PI) / 360)) / Math.PI) / 2;
const rgb = (h) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16) / 255);

/** Una capa del mapa. `segmentos`: [lat, lon, km, lat, lon, km]. `pasadas()` dice qué pintar: [{ radio, color, alfa, hasta, en }]. */
export function capa(id, segmentos, pasadas) {
  let mapa, gl, prog, vao, buf, U, cuantos, ox = 0, oy = 0, falta = segmentos;
  // Desde el primer punto y no desde el borde del mundo: con 32 bits, si no, tiembla de cerca.
  const datos = (l) => new Float32Array(l.flatMap(([a, b, k, c, d, m]) => PUNTAS.flatMap((p) => [x(b) - ox, y(a) - oy, x(d) - ox, y(c) - oy, k, m, ...p])));
  const cargar = (l) => {
    if (l.length) { ox = x(l[0][1]); oy = y(l[0][0]); }
    const d = l.length ? datos(l) : new Float32Array(PUNTAS.flatMap((p) => [0, 0, 0, 0, 0, 0, ...p])); cuantos = d.length / 8; gl.bindBuffer(gl.ARRAY_BUFFER, buf); gl.bufferData(gl.ARRAY_BUFFER, d, gl.DYNAMIC_DRAW); falta = null;
  };
  return {
    /** Cambia los segmentos. Se cargan al dibujar: afuera de ahí, el mapa no espera que le toquen la placa. */
    poner(l) { falta = l; },
    id, type: 'custom', renderingMode: '2d',
    onAdd(m, g) {
      mapa = m; gl = g; const s = (t, c) => { const z = gl.createShader(t); gl.shaderSource(z, c); gl.compileShader(z); return z; };
      prog = gl.createProgram(); gl.attachShader(prog, s(gl.VERTEX_SHADER, VERTICES)); gl.attachShader(prog, s(gl.FRAGMENT_SHADER, PIXELES)); ['a', 'b', 'km', 'punta'].forEach((n, i) => gl.bindAttribLocation(prog, i, n)); gl.linkProgram(prog);
      if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) { console.error('Estela:', gl.getProgramInfoLog(prog)); prog = null; return; }
      U = Object.fromEntries(['M', 'caja', 'radio', 'hasta', 'color'].map((n) => [n, gl.getUniformLocation(prog, n)]));
      vao = gl.createVertexArray(); buf = gl.createBuffer(); gl.bindVertexArray(vao); cargar(falta ?? segmentos);
      for (let i = 0; i < 4; i++) { gl.enableVertexAttribArray(i); gl.vertexAttribPointer(i, 2, gl.FLOAT, false, 32, i * 8); } gl.bindVertexArray(null);
    },
    render(_, { defaultProjectionData: { mainMatrix: m } }) {
      if (!prog) return; const r = mapa.getPixelRatio(), W = gl.drawingBufferWidth / 2, H = gl.drawingBufferHeight / 2;
      gl.useProgram(prog); gl.bindVertexArray(vao); if (falta) cargar(falta); gl.disable(gl.DEPTH_TEST); gl.disable(gl.STENCIL_TEST); gl.disable(gl.CULL_FACE); gl.uniform2f(U.caja, W, H);
      for (const { radio, color, alfa = 1, hasta = 0, en } of pasadas()) {
        // El auto va en el centro de su propia matriz: ahí la cuenta es exacta.
        const px = en ? x(en[1]) : ox, py = en ? y(en[0]) : oy, t = Array.from(m); for (let i = 0; i < 4; i++) t[12 + i] += m[i] * px + m[4 + i] * py;
        gl.uniformMatrix4fv(U.M, false, new Float32Array(t)); gl.uniform1f(U.radio, radio * r); gl.uniform1f(U.hasta, hasta); gl.uniform4f(U.color, ...rgb(color), alfa);
        gl.drawArrays(gl.TRIANGLES, 0, cuantos);
      }
      gl.bindVertexArray(null);
    },
    onRemove() { if (!gl) return; gl.deleteBuffer(buf); gl.deleteVertexArray(vao); gl.deleteProgram(prog); },
  };
}
