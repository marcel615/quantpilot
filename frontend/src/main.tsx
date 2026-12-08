import { createRoot } from 'react-dom/client';
import { App } from './app/App';
import { AuthProvider } from './features/auth/index';
import './styles.css';

const root = document.getElementById('root');
if (!root) {
  throw new Error('QuantPilot root element is missing');
}

createRoot(root).render(
  <AuthProvider>
    <App />
  </AuthProvider>,
);
