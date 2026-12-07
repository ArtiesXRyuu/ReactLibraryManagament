FROM golang:1.27.3-alpine@sha256:fa3d596898d9f126af7c01d14ee7597bab3f39cccf392ef36b69fe77cd681f18 AS build-gosu
ADD --checksum=sha256:33d7537d588ea49458b9509bcf4554bdf5ceacc66da71e5caa1058ea3b689c3b https://codeload.github.com/tianon/gosu/tar.gz/6456aaa0f3c854d199d0f037f068eb97515b7513 /tmp/gosu.tar.gz
ADD --checksum=sha256:fbd7c2599ef36388330302f30dd4a7a40808acd6b492db42e4db23129ad42a77 https://proxy.golang.org/github.com/moby/sys/user/@v/v0.1.0.info /modules/github.com/moby/sys/user/@v/v0.1.0.info
ADD --checksum=sha256:91a578705d847c83a40f0e3149724863961cef2b2d7ca4262b40cefe487eff03 https://proxy.golang.org/github.com/moby/sys/user/@v/v0.1.0.mod /modules/github.com/moby/sys/user/@v/v0.1.0.mod
ADD --checksum=sha256:85178932dc13b1c404c32e1b9f68fe88bf0b43e57dda39f24c45113e0bcf00ee https://proxy.golang.org/github.com/moby/sys/user/@v/v0.1.0.zip /modules/github.com/moby/sys/user/@v/v0.1.0.zip
ADD --checksum=sha256:e93abfc8737fa1e3f7e88ab6c26cf9e8cea4c2cc5378b829664d9f7948616235 https://proxy.golang.org/golang.org/x/sys/@v/v0.1.0.info /modules/golang.org/x/sys/@v/v0.1.0.info
ADD --checksum=sha256:f033333096fe198f3151deed93f2deba74e50bbfe7739134045bc3b7ce4a5024 https://proxy.golang.org/golang.org/x/sys/@v/v0.1.0.mod /modules/golang.org/x/sys/@v/v0.1.0.mod
ADD --checksum=sha256:e7cbe58ed3745ba63d482fe82603119bd635f9a5dd914ed95a4c1826fdcf54a7 https://proxy.golang.org/golang.org/x/sys/@v/v0.1.0.zip /modules/golang.org/x/sys/@v/v0.1.0.zip
WORKDIR /src/gosu
RUN tar -xzf /tmp/gosu.tar.gz --strip-components=1 && \
    CGO_ENABLED=0 GOTOOLCHAIN=local GOPROXY=file:///modules go build -mod=readonly -trimpath -o /out/gosu . && \
    go mod verify && /out/gosu --version && \
    cp /go/pkg/mod/github.com/moby/sys/user@v0.1.0/LICENSE /out/moby-user-LICENSE && \
    cp /go/pkg/mod/golang.org/x/sys@v0.1.0/LICENSE /out/go-x-sys-LICENSE

FROM mysql:8.4.13.1@sha256:8c233bad33d520a7aae1c1e619c3a9775f4a1ba2d463d692fada04ec7f40be00
# MySQL Shell is a separate administrative client. The server, classic clients,
# and upstream entrypoint remain available for initialization and backup.
RUN microdnf update -y sqlite-libs && microdnf clean all
RUN rpm -e mysql-shell && rm -rf /usr/lib/mysqlsh && ! command -v mysqlsh
COPY --from=build-gosu /out/gosu /usr/local/bin/gosu
COPY --from=build-gosu /src/gosu/LICENSE /usr/share/licenses/gosu/LICENSE
COPY --from=build-gosu /out/*-LICENSE /usr/share/licenses/gosu/
RUN gosu mysql true && mysqld --version
