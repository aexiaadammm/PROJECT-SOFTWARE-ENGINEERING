-- Clădiri, etaje și elementele unui plan de etaj (structura din data/sarmis/*/floor.json).
-- Toate coordonatele sunt în metri, cu originea (0,0) în colțul stânga-jos al etajului.
-- SQL compatibil PostgreSQL și H2 (MODE=PostgreSQL, folosit în teste).

create sequence buildings_seq start with 1 increment by 1;
create sequence floors_seq start with 1 increment by 1;
-- Comun pentru toate elementele de plan; pas 100 ca Hibernate să insereze pereții în loturi.
create sequence element_seq start with 1 increment by 100;

create table buildings (
    id        bigint primary key,
    name      varchar(200)     not null,
    latitude  double precision not null,
    longitude double precision not null
);

create table floors (
    id           bigint primary key,
    building_id  bigint       not null references buildings (id) on delete cascade,
    level        integer      not null,
    name         varchar(100) not null,
    title        varchar(200),
    source       varchar(300),
    width_m      double precision,
    height_m     double precision,
    scale_factor double precision,
    constraint uq_floors_building_level unique (building_id, level)
);

-- Camerele sunt doar poziția etichetei (fără contur).
create table rooms (
    id       bigint primary key,
    floor_id bigint       not null references floors (id) on delete cascade,
    name     varchar(200) not null,
    type     varchar(50),
    x        double precision not null,
    y        double precision not null
);

-- Pereții sunt segmente (x1,y1)-(x2,y2).
create table walls (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x1       double precision not null,
    y1       double precision not null,
    x2       double precision not null,
    y2       double precision not null
);

create table doors (
    id         bigint primary key,
    floor_id   bigint not null references floors (id) on delete cascade,
    hinge_x    double precision not null,
    hinge_y    double precision not null,
    closed_x   double precision not null,
    closed_y   double precision not null,
    open_x     double precision not null,
    open_y     double precision not null,
    width_m    double precision,
    leaf_found boolean
);

create table stairs (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    min_x    double precision not null,
    min_y    double precision not null,
    max_x    double precision not null,
    max_y    double precision not null,
    axis     varchar(10),
    treads   integer,
    tread_m  double precision,
    risers   integer,
    riser_m  double precision,
    note_x   double precision,
    note_y   double precision
);

create table evacuation_arrows (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200),
    dir_x    double precision,
    dir_y    double precision
);

-- Simboluri punctuale: ieșiri, intrări (pentru pompieri), hidranți, stingătoare, detectoare (simulate în demo).
create table exits (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200)
);

create table entrances (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200)
);

create table hydrants (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200)
);

create table extinguishers (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200)
);

create table detectors (
    id       bigint primary key,
    floor_id bigint not null references floors (id) on delete cascade,
    x        double precision not null,
    y        double precision not null,
    block    varchar(200)
);

create index ix_rooms_floor on rooms (floor_id);
create index ix_walls_floor on walls (floor_id);
create index ix_doors_floor on doors (floor_id);
create index ix_stairs_floor on stairs (floor_id);
create index ix_evacuation_arrows_floor on evacuation_arrows (floor_id);
create index ix_exits_floor on exits (floor_id);
create index ix_entrances_floor on entrances (floor_id);
create index ix_hydrants_floor on hydrants (floor_id);
create index ix_extinguishers_floor on extinguishers (floor_id);
create index ix_detectors_floor on detectors (floor_id);
