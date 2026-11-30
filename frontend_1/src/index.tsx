import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import 'bootstrap/dist/css/bootstrap.min.css';
import { LibrarySession } from './Auth/Session';
import { App } from './App';
import './App.css';

createRoot(document.getElementById('root')!).render(
    <BrowserRouter>
        <LibrarySession><App /></LibrarySession>
    </BrowserRouter>
);
