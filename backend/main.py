from fastapi import FastAPI

app = FastAPI(title="Aira Backend")


@app.get("/")
async def root():
    return {"message": "Welcome to Aira Backend API"}


@app.get("/health")
async def health_check():
    return {"status": "ok"}
