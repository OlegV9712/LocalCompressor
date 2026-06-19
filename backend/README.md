# VideoCompressor

ВАЖНО! 
Тут я делал сборку как чисто локальную исторую, под прод.историю нужна будто бы доработка

1. Build:

```bash
mvn -B -DskipTests package
```

2. Run:

```bash
java -jar target/videocompressor-0.0.1-SNAPSHOT.jar
```

API

POST /api/videos/compress
- multipart form field `file` accepts MP4 files
- returns JSON with original/compressed sizes, compression ratio, processing time, download URL

GET /api/videos/{id}/download
- downloads compressed MP4

Docker

Build the image:

```bash
docker build -t videocompressor:latest .
```

Run the container (expose port and mount storage):

```bash
docker run --rm -p 8080:8080 -v $(pwd)/storage:/app/storage videocompressor:latest
```

Notes and design decisions
- Uses `ProcessBuilder` to invoke `ffmpeg` and captures combined stdout/stderr.
- Stores compressed files under `storage/compressed` and metadata JSON under `storage/metadata`.
- Configuration values (CRF, resolution, bitrate, max file size) are in `application.yml` under `videocompressor`.
- Simple file validation is performed (content type/extension and size).
- Controller/Service/Configuration separation follows clean architecture principles.

Frontend UI

- A lightweight React + Vite UI is available in the `frontend/` folder. It provides a small upload panel, per-file progress bars, and download links for compressed videos.
- To run the frontend locally:

```bash
cd frontend
npm install
npm run dev
```

Set `VITE_BACKEND_URL` if your backend is on a different host/port.
