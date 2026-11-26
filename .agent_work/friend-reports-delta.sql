-- arco_friend_level_reports 差分上报 RPC（2026-10-29）
-- 日常只写 added/removed；无本地快照的首轮仍由 arco_submit_friend_reports 覆盖式 bootstrap。
-- 🔴 身份与权限口径同 friend-reports.sql：只认 JWT sub，唯一写入口为 SECURITY DEFINER RPC。

create or replace function public.arco_submit_friend_report_delta(
    p_level_id text,
    p_added text[],
    p_removed text[]
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_cloud_uid text;
begin
    v_cloud_uid := current_setting('request.jwt.claims', true)::json->>'sub';
    if v_cloud_uid is null or v_cloud_uid = '' then
        raise exception 'unauthorized';
    end if;

    insert into public.arco_friend_level_reports (cloud_uid, friend_uid, level_id)
    select v_cloud_uid, u, p_level_id
      from unnest(coalesce(p_added, '{}'::text[])) as u
     where u is not null and u <> ''
    on conflict (cloud_uid, friend_uid, level_id)
    do update set last_seen = now();

    delete from public.arco_friend_level_reports
     where cloud_uid = v_cloud_uid
       and level_id = p_level_id
       and friend_uid = any (coalesce(p_removed, '{}'::text[]));
end;
$$;

revoke all on function public.arco_submit_friend_report_delta(text, text[], text[]) from public;
revoke all on function public.arco_submit_friend_report_delta(text, text[], text[]) from anon;
grant execute on function public.arco_submit_friend_report_delta(text, text[], text[]) to authenticated;
