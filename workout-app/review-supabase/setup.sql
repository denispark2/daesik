-- setup.sql — 운동 플래너 후기 받는 표 (Supabase, 운동앱 전용 프로젝트)
-- 앱의 「후기 쓰기」가 구글 시트와 여기 두 곳에 같은 후기를 보냄.
-- 누구나(앱) 넣기만 가능. 읽기·고치기·지우기는 대시보드(나)만.
-- 비밀 키 없음. 앱에는 공개용 키(sb_publishable_…)만 들어감.

create table if not exists public.reviews (
  "번호"       bigint generated always as identity primary key,
  "받은 시각"  timestamptz not null default now(),
  "별점"       integer not null check ("별점" between 1 and 5),
  "후기"       text not null default '' check (char_length("후기") <= 2000),
  "이름"       text not null default '' check (char_length("이름") <= 40),   -- 쓴 경우만
  "앱 버전"    text check (char_length("앱 버전") <= 20),
  "안드로이드" text check (char_length("안드로이드") <= 20),
  "언어"       text check (char_length("언어") <= 10)
);

alter table public.reviews enable row level security;

drop policy if exists "누구나 후기 추가" on public.reviews;
create policy "누구나 후기 추가" on public.reviews
  for insert to anon, authenticated with check (true);

-- 새 프로젝트는 표 권한을 자동으로 안 줌 → 넣기만 열어 줌 (읽기 권한은 안 줌)
grant insert on public.reviews to anon, authenticated;

select count(*) as "후기 수" from public.reviews;
