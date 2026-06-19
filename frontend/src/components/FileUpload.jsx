import React, { useState, useEffect, useRef } from 'react'
import ProgressBar from './ProgressBar'

const BACKEND = import.meta.env.VITE_BACKEND_URL || 'http://localhost:8080'

function makeId() {
  return `${Date.now()}-${Math.random().toString(36).slice(2,8)}`
}

export default function FileUpload() {
  const [files, setFiles] = useState([])
  const [concurrency, setConcurrency] = useState(3)
  const [autoConcurrency, setAutoConcurrency] = useState(true)
  const [serverUp, setServerUp] = useState(false)
  const healthTimer = useRef(null)

  useEffect(() => {
    checkHealth()
    healthTimer.current = setInterval(checkHealth, 10000)
    return () => clearInterval(healthTimer.current)
  }, [])

  async function checkHealth() {
    try {
      const res = await fetch(`${BACKEND}/actuator/health`, { method: 'GET' })
      setServerUp(res.ok)
    } catch (err) {
      try {
        // fallback to root
        const r2 = await fetch(`${BACKEND}/`, { method: 'GET' })
        setServerUp(r2.ok)
      } catch (e) {
        setServerUp(false)
      }
    }
  }

  const fileInputRef = React.useRef(null)

  function handleSelect(e) {
    const selected = Array.from(e.target.files).map(f => ({
      file: f,
      id: makeId(),
      progress: 0,
      status: 'ready',
      downloadUrl: null,
      response: null,
      thumbnail: null,
    }))
    setFiles(prev => {
      const next = [...prev, ...selected]
      return next
    })
    // generate thumbnails asynchronously
    selected.forEach(genThumbnail)
  }

  useEffect(() => {
    if (autoConcurrency) {
      setConcurrency(Math.max(1, files.length))
    }
  }, [files, autoConcurrency])

  function openFileDialog() {
    if (fileInputRef.current) fileInputRef.current.click()
  }

  function genThumbnail(item) {
    const url = URL.createObjectURL(item.file)
    const video = document.createElement('video')
    video.preload = 'metadata'
    video.src = url
    video.muted = true
    video.playsInline = true
    video.currentTime = 1
    const onLoaded = () => {
      // seek to 1s or first frame
      video.currentTime = Math.min(1, Math.max(0, video.duration / 10))
    }
    video.addEventListener('loadedmetadata', onLoaded)
    video.addEventListener('seeked', () => {
      const canvas = document.createElement('canvas')
      canvas.width = Math.min(320, video.videoWidth)
      canvas.height = Math.min(180, video.videoHeight)
      const ctx = canvas.getContext('2d')
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height)
      const data = canvas.toDataURL('image/png')
      setFiles(prev => prev.map(p => p.id === item.id ? { ...p, thumbnail: data } : p))
      URL.revokeObjectURL(url)
    })
    video.addEventListener('error', () => {
      URL.revokeObjectURL(url)
    })
  }

  function uploadItem(item) {
    return new Promise((resolve) => {
      const form = new FormData()
      form.append('file', item.file)

      const xhr = new XMLHttpRequest()
      xhr.open('POST', `${BACKEND}/api/videos/compress`)

      xhr.upload.onprogress = (e) => {
        if (e.lengthComputable) {
          const percent = Math.round((e.loaded / e.total) * 100)
          setFiles(prev => prev.map(p => p.id === item.id ? { ...p, progress: percent } : p))
        }
      }

      xhr.onload = () => {
        // handled in onloadend for unified processing
      }

      xhr.onloadend = () => {
        if (xhr.status === 200) {
          try {
            const json = JSON.parse(xhr.responseText)
            // server now starts async compression: response contains id
            setFiles(prev => prev.map(p => p.id === item.id ? { ...p, status: 'processing', progress: 0, response: json, compressId: json.id } : p))
            // start polling status
            pollStatus(json.id, item.id)
            resolve(json)
          } catch (err) {
            setFiles(prev => prev.map(p => p.id === item.id ? { ...p, status: 'error', response: xhr.responseText } : p))
            resolve(null)
          }
        } else {
          const resp = xhr.responseText || `HTTP ${xhr.status}`
          setFiles(prev => prev.map(p => p.id === item.id ? { ...p, status: 'error', response: resp } : p))
          resolve(null)
        }
      }

      xhr.onerror = () => {
        setFiles(prev => prev.map(p => p.id === item.id ? { ...p, status: 'error', response: 'network_error' } : p))
        resolve(null)
      }

      setFiles(prev => prev.map(p => p.id === item.id ? { ...p, status: 'uploading' } : p))
      xhr.send(form)
    })
  }

  async function pollStatus(serverId, itemId) {
    const url = `${BACKEND}/api/videos/${serverId}/status`
    try {
      const res = await fetch(url)
      if (!res.ok) {
        setFiles(prev => prev.map(p => p.id === itemId ? { ...p, status: 'error', response: `status ${res.status}` } : p))
        return
      }
      const json = await res.json()
      if (json.status === 'processing') {
        setFiles(prev => prev.map(p => p.id === itemId ? { ...p, status: 'processing', progress: null, logs: json.logs } : p))
        setTimeout(() => pollStatus(serverId, itemId), 1500)
      } else if (json.status === 'done') {
        // set download url
        const downloadUrl = `${BACKEND}/api/videos/${serverId}/download`
        setFiles(prev => prev.map(p => p.id === itemId ? { ...p, status: 'done', progress: 100, downloadUrl, logs: json.logs } : p))
      } else {
        setFiles(prev => prev.map(p => p.id === itemId ? { ...p, status: 'error', response: json.logs || 'error', logs: json.logs } : p))
      }
    } catch (err) {
      setFiles(prev => prev.map(p => p.id === itemId ? { ...p, status: 'error', response: err.message } : p))
    }
  }

  async function processQueue(items, concurrencyLimit) {
    const queue = items.slice()
    let active = 0
    return new Promise((resolve) => {
      const results = []
      const next = () => {
        if (queue.length === 0 && active === 0) {
          resolve(results)
          return
        }
        while (active < concurrencyLimit && queue.length) {
          const item = queue.shift()
          active++
          uploadItem(item).then(res => {
            results.push({ id: item.id, res })
            active--
            next()
          })
        }
      }
      next()
    })
  }

  async function handleUploadAll() {
    const pending = files.filter(f => f.status === 'ready' || f.status === 'error')
    if (pending.length === 0) return
    await processQueue(pending, Math.max(1, Number(concurrency)))
  }

  function handleStartSingle(id) {
    const item = files.find(f => f.id === id)
    if (!item) return
    if (item.status === 'uploading') return
    // start single upload without affecting queue
    uploadItem(item)
  }

  function handleClear() {
    setFiles([])
  }

  return (
    <div className="upload">
      <div className="upload-panel">
        <input ref={fileInputRef} id="file" type="file" accept="video/mp4" multiple onChange={handleSelect} style={{display:'none'}} />
        <div className="controls">
          <button onClick={openFileDialog} className="btn browse">Обзор</button>
          <button onClick={handleUploadAll} className="btn primary">Upload & Compress</button>
          <button onClick={handleClear} className="btn">Clear</button>
        </div>

        <div className="status-group">
          <div className="server-indicator" style={{color: serverUp ? '#7ef4b7' : '#ff7b7b'}}>
            ● {serverUp ? 'Server Online' : 'Server Offline'}
          </div>

          <div className="concurrency-control">
            <label>Concurrency</label>
            <div className="concurrency-controls">
              <button className="small" onClick={() => { setAutoConcurrency(false); setConcurrency(Math.max(1, Number(concurrency) - 1)) }} disabled={!autoConcurrency ? false : false}>−</button>
              <div className="concurrency-value">{concurrency}</div>
              <button className="small" onClick={() => { setAutoConcurrency(false); setConcurrency(Number(concurrency) + 1) }}>+</button>
              <button className="small" onClick={() => setAutoConcurrency(!autoConcurrency)} style={{marginLeft:8}}>{autoConcurrency ? 'Auto' : 'Lock'}</button>
            </div>
          </div>
        </div>
      </div>

      <div className="list">
        {files.length === 0 && <div className="empty">No files selected</div>}
        {files.map(item => (
          <div className="item" key={item.id}>
            <div className="left" style={{display:'flex',gap:12,alignItems:'center'}}>
              {item.thumbnail ? <img src={item.thumbnail} alt="thumb" style={{width:120,height:68,objectFit:'cover',borderRadius:6}}/> : <div style={{width:120,height:68,background:'#081224',borderRadius:6}}/>}
              <div>
                <div className="name">{item.file.name}</div>
                <div className="meta">{(item.file.size / (1024*1024)).toFixed(2)} MB</div>
              </div>
            </div>
            <div className="right">
              <ProgressBar percent={item.progress} />
              <div className="status">{item.status}</div>
              {(item.status === 'ready' || item.status === 'error') && (
                <button className="btn small" onClick={() => handleStartSingle(item.id)} style={{marginLeft:8}}>Start</button>
              )}
              {item.downloadUrl && (
                <a className="download" href={item.downloadUrl} target="_blank" rel="noreferrer">Download</a>
              )}
              {item.status === 'error' && item.response && (
                <div style={{color:'#ff9b9b',marginLeft:8}}>Error: {typeof item.response === 'string' ? item.response.slice(0,120) : 'server error'}</div>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
