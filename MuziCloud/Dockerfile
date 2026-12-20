FROM golang:1.25-bookworm AS builder
WORKDIR /build
COPY host.go .
RUN CGO_ENABLED=0 go build -o /muzi host.go
FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends rclone ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=builder /muzi .
COPY audio.txt .
ENV HOME=/tmp
USER 65534
CMD ["/app/muzi"]
