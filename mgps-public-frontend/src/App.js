import './App.css';
import { BrowserRouter as Router, Routes, Route, Navigate } from "react-router-dom";
import Gallery from './components/Gallery/Gallery';
import HomePage from './website/HomePage';

function App() {
  return (
    <Router>
      <Routes>
        <Route path="/" element={<HomePage />} />
        <Route path="/gallery" element={<Gallery />} />
        {/* Old enquiry page: send visitors to the home page with the enquiry popup open. */}
        <Route path="/registrationQuery" element={<Navigate to="/#enquire" replace />} />
        <Route path="/*" element={<Navigate to="/" replace />} />
      </Routes>
    </Router>
  );
}

export default App;
