-- ============================================================================
-- CaroVN — Supabase Global Self-Learning Schema
-- Chạy file này trực tiếp trong Supabase SQL Editor
-- ============================================================================

-- 1. Kho dữ liệu ván đấu ẩn danh từ tất cả thiết bị (phục vụ Deep Verifier & Cloud GPU Training)
create table if not exists public.match_telemetry (
    id uuid primary key default gen_random_uuid(),
    board_size smallint not null check (board_size between 10 and 25),
    block_two_ends_no_win boolean not null default true,
    difficulty text not null check (difficulty in ('EASY', 'MEDIUM', 'HARD')),
    ai_player text not null check (ai_player in ('X', 'O')),
    winner text not null check (winner in ('X', 'O', 'DRAW')),
    moves jsonb not null, -- ["X:10,10", "O:10,11", ...]
    move_count smallint generated always as (jsonb_array_length(moves)) stored,
    app_version text not null default '1.0',
    processed boolean not null default false,
    created_at timestamptz not null default now()
);

-- Bổ sung cột processed nếu bảng đã được tạo trước đó
alter table public.match_telemetry
    add column if not exists processed boolean not null default false;

create index if not exists idx_match_telemetry_unprocessed
    on public.match_telemetry (processed, created_at asc)
    where processed = false;

create index if not exists idx_match_telemetry_ai_losses
    on public.match_telemetry (board_size, block_two_ends_no_win, difficulty, created_at desc);

-- 2. Sổ kinh nghiệm toàn cầu (Global Verified Book) — Server xuất ra sau khi Deep Verifier / GPU kiểm chứng
create table if not exists public.global_experience_book (
    id bigserial primary key,
    board_size smallint not null default 20,
    block_two_ends_no_win boolean not null default true,
    zobrist_hash bigint not null,
    best_row smallint not null,
    best_col smallint not null,
    confidence real not null default 1.0,
    book_version integer not null default 1,
    updated_at timestamptz not null default now(),
    unique (board_size, block_two_ends_no_win, zobrist_hash)
);

create index if not exists idx_global_book_lookup
    on public.global_experience_book (board_size, block_two_ends_no_win, book_version desc);

-- 3. Quản lý phiên bản Model Mạng Nơ-ron (LiteRT / TFLite) huấn luyện trên Cloud GPU
create table if not exists public.ai_model_releases (
    id bigserial primary key,
    version text not null unique,
    board_size smallint not null default 20,
    elo_rating integer not null default 1500,
    download_url text not null,
    sha256 text not null,
    file_size_bytes bigint not null,
    is_active boolean not null default false,
    created_at timestamptz not null default now()
);

-- ============================================================================
-- Row Level Security (RLS) — An toàn cho khóa anon trên Android Client
-- ============================================================================
alter table public.match_telemetry enable row level security;
alter table public.global_experience_book enable row level security;
alter table public.ai_model_releases enable row level security;

-- Client chỉ được INSERT ván đấu mới (không được đọc/sửa/xoá dữ liệu người khác)
drop policy if exists "anon_insert_telemetry" on public.match_telemetry;
create policy "anon_insert_telemetry"
    on public.match_telemetry
    for insert
    to anon
    with check (jsonb_array_length(moves) >= 4 and jsonb_array_length(moves) <= 625);

-- Client chỉ được SELECT Global Book & Active Model Releases
drop policy if exists "anon_read_global_book" on public.global_experience_book;
create policy "anon_read_global_book"
    on public.global_experience_book
    for select
    to anon
    using (true);

drop policy if exists "anon_read_active_models" on public.ai_model_releases;
create policy "anon_read_active_models"
    on public.ai_model_releases
    for select
    to anon
    using (is_active = true);

-- Cấp quyền tối thiểu cho role anon và toàn quyền bảng/sequence cho service_role
grant usage on schema public to anon, service_role;
grant insert on table public.match_telemetry to anon;
grant select on table public.global_experience_book to anon;
grant select on table public.ai_model_releases to anon;
grant all on table public.match_telemetry, public.global_experience_book, public.ai_model_releases to service_role;
grant usage, select on all sequences in schema public to service_role;
