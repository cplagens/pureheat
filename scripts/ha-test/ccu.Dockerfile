# Virtual CCU (https://github.com/SukramJ/godevccu), built from a pinned tag.
FROM golang:1.27-alpine AS build
RUN go install sukramj.dev/godevccu/cmd/godevccu@v0.16.1

FROM alpine:3
COPY --from=build /go/bin/godevccu /usr/local/bin/godevccu
WORKDIR /data
ENTRYPOINT ["/usr/local/bin/godevccu"]
