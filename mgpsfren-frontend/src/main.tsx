import React from 'react';
import ReactDOM from 'react-dom/client';
import App from './App';
import './styles.css';
import { applySchoolTheme } from './theme';
import { startTableLabels } from './tableLabels';

// Re-apply the last school theme immediately; App refreshes it once the school loads.
applySchoolTheme(localStorage.getItem('mgps-theme'));

startTableLabels();

ReactDOM.createRoot(document.getElementById('root') as HTMLElement).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);
