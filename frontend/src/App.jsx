import React from 'react'
import FileUpload from './components/FileUpload'

export default function App() {
  return (
    <div className="app">
      <header className="header">
        <h1>Video Compressor</h1>
        <p>Upload MP4 files and get compressed H.264/AAC MP4s back.</p>
      </header>

      <main className="container">
        <FileUpload />
      </main>

      <footer className="footer">Built with ❤️ — Vite + React</footer>
    </div>
  )
}
