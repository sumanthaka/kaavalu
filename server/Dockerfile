FROM golang:1.27.5-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY *.go ./
RUN CGO_ENABLED=0 go build -ldflags="-s -w" -o /cctv-server .

# ffmpeg saves recording clips (/api/clip); everything else is the one Go binary.
FROM alpine:3.21
RUN apk add --no-cache ffmpeg
COPY --from=build /cctv-server /cctv-server
ENTRYPOINT ["/cctv-server"]
