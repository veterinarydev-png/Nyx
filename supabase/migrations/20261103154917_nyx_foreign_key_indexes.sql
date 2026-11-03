-- Add indexes for foreign-key columns identified by Supabase Performance Advisors.
begin;

create index if not exists admin_profiles_created_by_idx on public.admin_profiles(created_by);
create index if not exists conversations_blocked_by_idx on public.conversations(blocked_by);
create index if not exists conversations_requested_by_idx on public.conversations(requested_by);
create index if not exists group_members_added_by_idx on public.group_members(added_by);
create index if not exists group_messages_media_id_idx on public.group_messages(media_id);
create index if not exists groups_owner_id_idx on public.groups(owner_id);
create index if not exists messages_media_id_idx on public.messages(media_id);
create index if not exists parental_live_sessions_ended_by_idx on public.parental_live_sessions(ended_by);
create index if not exists parental_live_sessions_parent_link_id_idx on public.parental_live_sessions(parent_link_id);
create index if not exists parental_live_signals_from_user_id_idx on public.parental_live_signals(from_user_id);
create index if not exists parental_live_signals_to_user_id_idx on public.parental_live_signals(to_user_id);
create index if not exists reports_conversation_id_idx on public.reports(conversation_id);
create index if not exists reports_evidence_media_id_idx on public.reports(evidence_media_id);
create index if not exists reports_group_message_id_idx on public.reports(group_message_id);
create index if not exists reports_message_id_idx on public.reports(message_id);
create index if not exists reports_reporter_id_idx on public.reports(reporter_id);
create index if not exists reports_reviewed_by_idx on public.reports(reviewed_by);
create index if not exists reports_target_user_id_idx on public.reports(target_user_id);

commit;
