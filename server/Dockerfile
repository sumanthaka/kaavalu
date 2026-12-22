# ffmpeg saves recording clips (/api/clip); everything else is the one Go binary.
FROM alpine:3.21
RUN apk add --no-cache ffmpeg
COPY cctv-server /cctv-server
ENTRYPOINT ["/cctv-server"]
