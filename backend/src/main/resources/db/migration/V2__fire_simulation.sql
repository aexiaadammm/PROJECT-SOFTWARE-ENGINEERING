-- Simularea incendiului (DEMO: focul și senzorii sunt SIMULAȚI, nu sunt date reale).

-- Detectoare virtuale, generate câte unul pe cameră când etajul nu are detectoare în plan.
alter table detectors add column simulated boolean not null default false;

create sequence fire_incidents_seq start with 1 increment by 1;
create sequence fire_events_seq start with 1 increment by 50;

-- Un incendiu simulat pe un etaj. floor_id și room_id nu au cheie străină: istoricul (replay-ul)
-- rămâne și după ce etajul e reimportat (camerele primesc atunci id-uri noi; numele e păstrat în eveniment).
create table fire_incidents (
    id             bigint primary key,
    floor_id       bigint       not null,
    origin_room_id bigint       not null,
    origin_room    varchar(200) not null,
    step_seconds   integer      not null,
    status         varchar(20)  not null,
    started_at     timestamp with time zone not null,
    ended_at       timestamp with time zone
);

-- Ce „au văzut” detectoarele (sau simularea, dacă în cameră nu e niciun detector), în ordine.
create table fire_events (
    id                 bigint primary key,
    incident_id        bigint       not null references fire_incidents (id) on delete cascade,
    step               integer      not null,
    occurred_at        timestamp with time zone not null,
    type               varchar(10)  not null,
    room_id            bigint       not null,
    room_name          varchar(200) not null,
    detector_id        bigint,
    detector_simulated boolean
);

create index ix_fire_incidents_floor on fire_incidents (floor_id);
create index ix_fire_events_incident on fire_events (incident_id, step, id);
