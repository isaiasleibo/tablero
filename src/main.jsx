import { createRoot } from 'react-dom/client';
import './estilos.css';
import { inicial } from './lib/puente.js';
import { App } from './App.jsx';

if (inicial.ventana) document.body.classList.add('ventana');
// Con la letra puesta: hay textos que se miden para que entren.
await Promise.all([500, 600, 700].map((p) => document.fonts.load(`${p} 14px Inter`)));
createRoot(document.getElementById('app')).render(<App />);
