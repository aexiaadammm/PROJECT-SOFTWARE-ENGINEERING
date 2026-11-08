-- Rapoartele ocupanților (DEMO). Fără date personale: doar un id anonim de sesiune (UUID generat în browser),
-- locul (etaj, cameră), ora și tipul raportului. Toate sunt „neconfirmate” până le verifică un pompier.
-- Fără chei străine spre clădiri/etaje: istoricul rămâne și după un reimport (camerele primesc id-uri noi).

create sequence occupant_reports_seq start with 1 increment by 50;

create table occupant_reports (
    id          bigint primary key,
    session_id  varchar(36)  not null,
    building_id bigint       not null,
    floor_id    bigint       not null,
    room_id     bigint,
    room_name   varchar(200),
    x           double precision,
    y           double precision,
    type        varchar(20)  not null,
    -- Pentru NEED_HELP: motivele, separate prin virgulă (TRAPPED, INJURED, REDUCED_MOBILITY, SMOKE_IN_ROOM).
    reasons     varchar(200),
    status      varchar(20)  not null,
    created_at  timestamp with time zone not null,
    -- Setat când simularea etajului e resetată: raportul nu mai contează pentru rute și urgențe.
    cleared_at  timestamp with time zone
);

create index ix_occupant_reports_building on occupant_reports (building_id, created_at);
create index ix_occupant_reports_floor on occupant_reports (floor_id, created_at);
