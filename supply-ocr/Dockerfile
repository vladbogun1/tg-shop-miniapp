# Text recognizer of the supplies (see README.md). Internal service: the backend calls it, nothing else.
FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 OMP_NUM_THREADS=2
RUN pip install --no-cache-dir --root-user-action=ignore \
      onnxruntime==1.31.1 numpy==2.5.4 pillow==13.0.0 rapidocr==3.10.1

WORKDIR /app
COPY fetch_models.py .
RUN mkdir /models && python fetch_models.py /models && rm fetch_models.py

COPY recognize.py server.py ./
RUN useradd --system --no-create-home ocr
USER ocr

EXPOSE 8091
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
  CMD python -c "import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8091/health', timeout=4).status == 200 else 1)"
CMD ["python", "server.py"]
