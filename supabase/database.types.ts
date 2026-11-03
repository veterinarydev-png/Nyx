export type Json =
  | string
  | number
  | boolean
  | null
  | { [key: string]: Json | undefined }
  | Json[]

export type Database = {
  // Allows to automatically instantiate createClient with right options
  // instead of createClient<Database, { PostgrestVersion: 'XX' }>(URL, KEY)
  __InternalSupabase: {
    PostgrestVersion: "14.18"
  }
  public: {
    Tables: {
      account_recovery_credentials: {
        Row: {
          attempt_count: number
          code_hash: string
          created_at: string
          used_at: string | null
          user_id: string
        }
        Insert: {
          attempt_count?: number
          code_hash: string
          created_at?: string
          used_at?: string | null
          user_id: string
        }
        Update: {
          attempt_count?: number
          code_hash?: string
          created_at?: string
          used_at?: string | null
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "account_recovery_credentials_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: true
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      account_security_events: {
        Row: {
          event_type: string
          id: number
          ip_hash: string
          metadata: Json
          occurred_at: string
          outcome: string
          provider: string
          user_agent_hash: string
          user_id: string | null
        }
        Insert: {
          event_type: string
          id?: never
          ip_hash?: string
          metadata?: Json
          occurred_at?: string
          outcome?: string
          provider?: string
          user_agent_hash?: string
          user_id?: string | null
        }
        Update: {
          event_type?: string
          id?: never
          ip_hash?: string
          metadata?: Json
          occurred_at?: string
          outcome?: string
          provider?: string
          user_agent_hash?: string
          user_id?: string | null
        }
        Relationships: [
          {
            foreignKeyName: "account_security_events_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      admin_access_log: {
        Row: {
          action: string
          actor_id: string
          actor_role: string
          created_at: string
          id: number
          metadata: Json
          outcome: string
          reason: string
          request_id: string
          request_ip_hash: string
          resource_id: string
          resource_type: string
          target_user_id: string | null
          user_agent_hash: string
        }
        Insert: {
          action: string
          actor_id: string
          actor_role: string
          created_at?: string
          id?: never
          metadata?: Json
          outcome?: string
          reason: string
          request_id?: string
          request_ip_hash?: string
          resource_id?: string
          resource_type: string
          target_user_id?: string | null
          user_agent_hash?: string
        }
        Update: {
          action?: string
          actor_id?: string
          actor_role?: string
          created_at?: string
          id?: never
          metadata?: Json
          outcome?: string
          reason?: string
          request_id?: string
          request_ip_hash?: string
          resource_id?: string
          resource_type?: string
          target_user_id?: string | null
          user_agent_hash?: string
        }
        Relationships: [
          {
            foreignKeyName: "admin_access_log_actor_id_fkey"
            columns: ["actor_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "admin_access_log_target_user_id_fkey"
            columns: ["target_user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      admin_audit: {
        Row: {
          action: string
          actor_id: string
          created_at: string
          details: Json
          entity_id: string
          entity_type: string
          id: number
          ip_hash: string
        }
        Insert: {
          action: string
          actor_id: string
          created_at?: string
          details?: Json
          entity_id: string
          entity_type: string
          id?: never
          ip_hash?: string
        }
        Update: {
          action?: string
          actor_id?: string
          created_at?: string
          details?: Json
          entity_id?: string
          entity_type?: string
          id?: never
          ip_hash?: string
        }
        Relationships: [
          {
            foreignKeyName: "admin_audit_actor_id_fkey"
            columns: ["actor_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      admin_profiles: {
        Row: {
          active: boolean
          capabilities: Json
          created_at: string
          created_by: string
          user_id: string
        }
        Insert: {
          active?: boolean
          capabilities?: Json
          created_at?: string
          created_by: string
          user_id: string
        }
        Update: {
          active?: boolean
          capabilities?: Json
          created_at?: string
          created_by?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "admin_profiles_created_by_fkey"
            columns: ["created_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "admin_profiles_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: true
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      auth_rate_limits: {
        Row: {
          attempt_count: number
          blocked_until: string | null
          key_hash: string
          updated_at: string
          window_started_at: string
        }
        Insert: {
          attempt_count?: number
          blocked_until?: string | null
          key_hash: string
          updated_at?: string
          window_started_at: string
        }
        Update: {
          attempt_count?: number
          blocked_until?: string | null
          key_hash?: string
          updated_at?: string
          window_started_at?: string
        }
        Relationships: []
      }
      conversations: {
        Row: {
          blocked_by: string | null
          created_at: string
          id: string
          requested_by: string
          status: string
          user_a: string
          user_b: string
        }
        Insert: {
          blocked_by?: string | null
          created_at?: string
          id?: string
          requested_by: string
          status: string
          user_a: string
          user_b: string
        }
        Update: {
          blocked_by?: string | null
          created_at?: string
          id?: string
          requested_by?: string
          status?: string
          user_a?: string
          user_b?: string
        }
        Relationships: [
          {
            foreignKeyName: "conversations_blocked_by_fkey"
            columns: ["blocked_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "conversations_requested_by_fkey"
            columns: ["requested_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "conversations_user_a_fkey"
            columns: ["user_a"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "conversations_user_b_fkey"
            columns: ["user_b"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      device_tokens: {
        Row: {
          created_at: string
          id: string
          platform: string
          token: string
          updated_at: string
          user_id: string
        }
        Insert: {
          created_at?: string
          id?: string
          platform?: string
          token: string
          updated_at?: string
          user_id: string
        }
        Update: {
          created_at?: string
          id?: string
          platform?: string
          token?: string
          updated_at?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "device_tokens_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      events: {
        Row: {
          created_at: string
          id: number
          payload: Json
          type: string
          user_id: string
        }
        Insert: {
          created_at?: string
          id?: never
          payload?: Json
          type: string
          user_id: string
        }
        Update: {
          created_at?: string
          id?: never
          payload?: Json
          type?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "events_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      group_members: {
        Row: {
          added_by: string
          group_id: string
          joined_at: string
          role: string
          user_id: string
        }
        Insert: {
          added_by: string
          group_id: string
          joined_at?: string
          role?: string
          user_id: string
        }
        Update: {
          added_by?: string
          group_id?: string
          joined_at?: string
          role?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "group_members_added_by_fkey"
            columns: ["added_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "group_members_group_id_fkey"
            columns: ["group_id"]
            isOneToOne: false
            referencedRelation: "groups"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "group_members_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      group_messages: {
        Row: {
          body: string
          client_id: string
          created_at: string
          deleted: boolean
          group_id: string
          id: string
          media_id: string | null
          sender_id: string
        }
        Insert: {
          body?: string
          client_id: string
          created_at?: string
          deleted?: boolean
          group_id: string
          id?: string
          media_id?: string | null
          sender_id: string
        }
        Update: {
          body?: string
          client_id?: string
          created_at?: string
          deleted?: boolean
          group_id?: string
          id?: string
          media_id?: string | null
          sender_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "group_messages_group_id_fkey"
            columns: ["group_id"]
            isOneToOne: false
            referencedRelation: "groups"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "group_messages_media_id_fkey"
            columns: ["media_id"]
            isOneToOne: false
            referencedRelation: "media_assets"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "group_messages_sender_id_fkey"
            columns: ["sender_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      groups: {
        Row: {
          created_at: string
          description: string
          id: string
          name: string
          owner_id: string
          updated_at: string
        }
        Insert: {
          created_at?: string
          description?: string
          id?: string
          name: string
          owner_id: string
          updated_at?: string
        }
        Update: {
          created_at?: string
          description?: string
          id?: string
          name?: string
          owner_id?: string
          updated_at?: string
        }
        Relationships: [
          {
            foreignKeyName: "groups_owner_id_fkey"
            columns: ["owner_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      location_shares: {
        Row: {
          accuracy_m: number
          created_at: string
          expires_at: string
          id: string
          latitude: number
          longitude: number
          owner_id: string
          scope_id: string
          scope_type: string
          stopped_at: string | null
          updated_at: string
        }
        Insert: {
          accuracy_m?: number
          created_at?: string
          expires_at: string
          id?: string
          latitude: number
          longitude: number
          owner_id: string
          scope_id: string
          scope_type: string
          stopped_at?: string | null
          updated_at?: string
        }
        Update: {
          accuracy_m?: number
          created_at?: string
          expires_at?: string
          id?: string
          latitude?: number
          longitude?: number
          owner_id?: string
          scope_id?: string
          scope_type?: string
          stopped_at?: string | null
          updated_at?: string
        }
        Relationships: [
          {
            foreignKeyName: "location_shares_owner_id_fkey"
            columns: ["owner_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      media_assets: {
        Row: {
          created_at: string
          id: string
          mime_type: string
          object_key: string
          original_name: string
          owner_id: string
          scope_id: string
          scope_type: string
          size_bytes: number
        }
        Insert: {
          created_at?: string
          id?: string
          mime_type: string
          object_key: string
          original_name?: string
          owner_id: string
          scope_id: string
          scope_type: string
          size_bytes: number
        }
        Update: {
          created_at?: string
          id?: string
          mime_type?: string
          object_key?: string
          original_name?: string
          owner_id?: string
          scope_id?: string
          scope_type?: string
          size_bytes?: number
        }
        Relationships: [
          {
            foreignKeyName: "media_assets_owner_id_fkey"
            columns: ["owner_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      messages: {
        Row: {
          body: string
          client_id: string
          conv_id: string
          created_at: string
          deleted: boolean
          edited_at: string | null
          id: string
          media_id: string | null
          reply_preview: string | null
          sender_id: string
        }
        Insert: {
          body?: string
          client_id: string
          conv_id: string
          created_at?: string
          deleted?: boolean
          edited_at?: string | null
          id?: string
          media_id?: string | null
          reply_preview?: string | null
          sender_id: string
        }
        Update: {
          body?: string
          client_id?: string
          conv_id?: string
          created_at?: string
          deleted?: boolean
          edited_at?: string | null
          id?: string
          media_id?: string | null
          reply_preview?: string | null
          sender_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "messages_conv_id_fkey"
            columns: ["conv_id"]
            isOneToOne: false
            referencedRelation: "conversations"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "messages_media_id_fkey"
            columns: ["media_id"]
            isOneToOne: false
            referencedRelation: "media_assets"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "messages_sender_id_fkey"
            columns: ["sender_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      nearby_presence: {
        Row: {
          created_at: string
          expires_at: string
          presence_id: string
          radio_id: string
          user_id: string
        }
        Insert: {
          created_at?: string
          expires_at: string
          presence_id?: string
          radio_id: string
          user_id: string
        }
        Update: {
          created_at?: string
          expires_at?: string
          presence_id?: string
          radio_id?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "nearby_presence_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      nyx_import_runs: {
        Row: {
          completed_at: string | null
          id: string
          imported_counts: Json
          initiated_by: string | null
          notes: string
          source_counts: Json
          source_database_id: string
          source_snapshot_ref: string
          source_system: string
          started_at: string
          status: string
          validation_results: Json
        }
        Insert: {
          completed_at?: string | null
          id?: string
          imported_counts?: Json
          initiated_by?: string | null
          notes?: string
          source_counts?: Json
          source_database_id: string
          source_snapshot_ref?: string
          source_system?: string
          started_at?: string
          status?: string
          validation_results?: Json
        }
        Update: {
          completed_at?: string | null
          id?: string
          imported_counts?: Json
          initiated_by?: string | null
          notes?: string
          source_counts?: Json
          source_database_id?: string
          source_snapshot_ref?: string
          source_system?: string
          started_at?: string
          status?: string
          validation_results?: Json
        }
        Relationships: [
          {
            foreignKeyName: "nyx_import_runs_initiated_by_fkey"
            columns: ["initiated_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      nyx_legacy_id_map: {
        Row: {
          entity_type: string
          import_run_id: string | null
          imported_at: string
          legacy_id: string
          supabase_id: string
        }
        Insert: {
          entity_type: string
          import_run_id?: string | null
          imported_at?: string
          legacy_id: string
          supabase_id: string
        }
        Update: {
          entity_type?: string
          import_run_id?: string | null
          imported_at?: string
          legacy_id?: string
          supabase_id?: string
        }
        Relationships: []
      }
      parent_link_evidence: {
        Row: {
          created_at: string
          document_kind: string
          id: string
          mime_type: string
          object_key: string
          parent_link_id: string
          review_note: string
          review_status: string
          reviewed_at: string | null
          reviewed_by: string | null
          size_bytes: number
          uploaded_by: string
        }
        Insert: {
          created_at?: string
          document_kind?: string
          id?: string
          mime_type: string
          object_key: string
          parent_link_id: string
          review_note?: string
          review_status?: string
          reviewed_at?: string | null
          reviewed_by?: string | null
          size_bytes: number
          uploaded_by: string
        }
        Update: {
          created_at?: string
          document_kind?: string
          id?: string
          mime_type?: string
          object_key?: string
          parent_link_id?: string
          review_note?: string
          review_status?: string
          reviewed_at?: string | null
          reviewed_by?: string | null
          size_bytes?: number
          uploaded_by?: string
        }
        Relationships: [
          {
            foreignKeyName: "parent_link_evidence_parent_link_id_fkey"
            columns: ["parent_link_id"]
            isOneToOne: false
            referencedRelation: "parent_links"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parent_link_evidence_reviewed_by_fkey"
            columns: ["reviewed_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parent_link_evidence_uploaded_by_fkey"
            columns: ["uploaded_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      parent_links: {
        Row: {
          accepted_at: string | null
          child_id: string
          created_at: string
          guardian_id: string
          guardian_verified_at: string | null
          id: string
          status: string
        }
        Insert: {
          accepted_at?: string | null
          child_id: string
          created_at?: string
          guardian_id: string
          guardian_verified_at?: string | null
          id?: string
          status?: string
        }
        Update: {
          accepted_at?: string | null
          child_id?: string
          created_at?: string
          guardian_id?: string
          guardian_verified_at?: string | null
          id?: string
          status?: string
        }
        Relationships: [
          {
            foreignKeyName: "parent_links_child_id_fkey"
            columns: ["child_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parent_links_guardian_id_fkey"
            columns: ["guardian_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      parental_live_sessions: {
        Row: {
          accepted_at: string | null
          child_id: string
          child_last_seen_at: string | null
          child_started_at: string | null
          end_reason: string
          ended_at: string | null
          ended_by: string | null
          expires_at: string
          guardian_id: string
          guardian_last_seen_at: string | null
          id: string
          media_mode: string
          parent_link_id: string
          requested_at: string
          status: string
        }
        Insert: {
          accepted_at?: string | null
          child_id: string
          child_last_seen_at?: string | null
          child_started_at?: string | null
          end_reason?: string
          ended_at?: string | null
          ended_by?: string | null
          expires_at: string
          guardian_id: string
          guardian_last_seen_at?: string | null
          id?: string
          media_mode: string
          parent_link_id: string
          requested_at?: string
          status: string
        }
        Update: {
          accepted_at?: string | null
          child_id?: string
          child_last_seen_at?: string | null
          child_started_at?: string | null
          end_reason?: string
          ended_at?: string | null
          ended_by?: string | null
          expires_at?: string
          guardian_id?: string
          guardian_last_seen_at?: string | null
          id?: string
          media_mode?: string
          parent_link_id?: string
          requested_at?: string
          status?: string
        }
        Relationships: [
          {
            foreignKeyName: "parental_live_sessions_child_id_fkey"
            columns: ["child_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parental_live_sessions_ended_by_fkey"
            columns: ["ended_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parental_live_sessions_guardian_id_fkey"
            columns: ["guardian_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parental_live_sessions_parent_link_id_fkey"
            columns: ["parent_link_id"]
            isOneToOne: false
            referencedRelation: "parent_links"
            referencedColumns: ["id"]
          },
        ]
      }
      parental_live_signals: {
        Row: {
          created_at: string
          from_user_id: string
          id: number
          payload: Json
          session_id: string
          signal_type: string
          to_user_id: string
        }
        Insert: {
          created_at?: string
          from_user_id: string
          id?: never
          payload: Json
          session_id: string
          signal_type: string
          to_user_id: string
        }
        Update: {
          created_at?: string
          from_user_id?: string
          id?: never
          payload?: Json
          session_id?: string
          signal_type?: string
          to_user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "parental_live_signals_from_user_id_fkey"
            columns: ["from_user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parental_live_signals_session_id_fkey"
            columns: ["session_id"]
            isOneToOne: false
            referencedRelation: "parental_live_sessions"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "parental_live_signals_to_user_id_fkey"
            columns: ["to_user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      profiles: {
        Row: {
          account_status: string
          avatar_path: string | null
          bio: string
          birth_date: string | null
          created_at: string
          display_name: string
          email: string | null
          email_verified_at: string | null
          id: string
          phone_e164: string | null
          phone_verified_at: string | null
          role: string
          updated_at: string
          username: string
        }
        Insert: {
          account_status?: string
          avatar_path?: string | null
          bio?: string
          birth_date?: string | null
          created_at?: string
          display_name: string
          email?: string | null
          email_verified_at?: string | null
          id: string
          phone_e164?: string | null
          phone_verified_at?: string | null
          role?: string
          updated_at?: string
          username: string
        }
        Update: {
          account_status?: string
          avatar_path?: string | null
          bio?: string
          birth_date?: string | null
          created_at?: string
          display_name?: string
          email?: string | null
          email_verified_at?: string | null
          id?: string
          phone_e164?: string | null
          phone_verified_at?: string | null
          role?: string
          updated_at?: string
          username?: string
        }
        Relationships: []
      }
      report_rate_limits: {
        Row: {
          attempt_count: number
          updated_at: string
          user_id: string
          window_started_at: string
        }
        Insert: {
          attempt_count: number
          updated_at?: string
          user_id: string
          window_started_at: string
        }
        Update: {
          attempt_count?: number
          updated_at?: string
          user_id?: string
          window_started_at?: string
        }
        Relationships: [
          {
            foreignKeyName: "report_rate_limits_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: true
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      reports: {
        Row: {
          conversation_id: string | null
          created_at: string
          details: string
          evidence_body: string
          evidence_captured_at: string | null
          evidence_kind: string
          evidence_media_id: string | null
          evidence_sender_username: string
          group_id: string | null
          group_message_id: string | null
          id: string
          message_id: string | null
          reason: string
          reporter_id: string
          resolution: string
          reviewed_at: string | null
          reviewed_by: string | null
          status: string
          target_user_id: string | null
        }
        Insert: {
          conversation_id?: string | null
          created_at?: string
          details?: string
          evidence_body?: string
          evidence_captured_at?: string | null
          evidence_kind?: string
          evidence_media_id?: string | null
          evidence_sender_username?: string
          group_id?: string | null
          group_message_id?: string | null
          id?: string
          message_id?: string | null
          reason: string
          reporter_id: string
          resolution?: string
          reviewed_at?: string | null
          reviewed_by?: string | null
          status?: string
          target_user_id?: string | null
        }
        Update: {
          conversation_id?: string | null
          created_at?: string
          details?: string
          evidence_body?: string
          evidence_captured_at?: string | null
          evidence_kind?: string
          evidence_media_id?: string | null
          evidence_sender_username?: string
          group_id?: string | null
          group_message_id?: string | null
          id?: string
          message_id?: string | null
          reason?: string
          reporter_id?: string
          resolution?: string
          reviewed_at?: string | null
          reviewed_by?: string | null
          status?: string
          target_user_id?: string | null
        }
        Relationships: [
          {
            foreignKeyName: "reports_conversation_id_fkey"
            columns: ["conversation_id"]
            isOneToOne: false
            referencedRelation: "conversations"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_evidence_media_id_fkey"
            columns: ["evidence_media_id"]
            isOneToOne: false
            referencedRelation: "media_assets"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_group_id_fkey"
            columns: ["group_id"]
            isOneToOne: false
            referencedRelation: "groups"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_group_message_id_fkey"
            columns: ["group_message_id"]
            isOneToOne: false
            referencedRelation: "group_messages"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_message_id_fkey"
            columns: ["message_id"]
            isOneToOne: false
            referencedRelation: "messages"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_reporter_id_fkey"
            columns: ["reporter_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_reviewed_by_fkey"
            columns: ["reviewed_by"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
          {
            foreignKeyName: "reports_target_user_id_fkey"
            columns: ["target_user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      stories: {
        Row: {
          body: string
          created_at: string
          expires_at: string
          id: string
          user_id: string
        }
        Insert: {
          body: string
          created_at?: string
          expires_at: string
          id?: string
          user_id: string
        }
        Update: {
          body?: string
          created_at?: string
          expires_at?: string
          id?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "stories_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
      system_flags: {
        Row: {
          key: string
          updated_at: string
          value: Json
        }
        Insert: {
          key: string
          updated_at?: string
          value: Json
        }
        Update: {
          key?: string
          updated_at?: string
          value?: Json
        }
        Relationships: []
      }
      user_sessions: {
        Row: {
          created_at: string
          device_name: string
          expires_at: string | null
          ip_hash: string
          last_seen_at: string
          platform: string
          revoked_at: string | null
          session_id: string
          user_agent_hash: string
          user_id: string
        }
        Insert: {
          created_at?: string
          device_name?: string
          expires_at?: string | null
          ip_hash?: string
          last_seen_at?: string
          platform?: string
          revoked_at?: string | null
          session_id: string
          user_agent_hash?: string
          user_id: string
        }
        Update: {
          created_at?: string
          device_name?: string
          expires_at?: string | null
          ip_hash?: string
          last_seen_at?: string
          platform?: string
          revoked_at?: string | null
          session_id?: string
          user_agent_hash?: string
          user_id?: string
        }
        Relationships: [
          {
            foreignKeyName: "user_sessions_user_id_fkey"
            columns: ["user_id"]
            isOneToOne: false
            referencedRelation: "profiles"
            referencedColumns: ["id"]
          },
        ]
      }
    }
    Views: {
      [_ in never]: never
    }
    Functions: {
      nyx_register_auth_failure: {
        Args: {
          p_block_seconds?: number
          p_key_hash: string
          p_max_attempts?: number
          p_now: string
          p_window_seconds?: number
        }
        Returns: boolean
      }
    }
    Enums: {
      [_ in never]: never
    }
    CompositeTypes: {
      [_ in never]: never
    }
  }
}

type DatabaseWithoutInternals = Omit<Database, "__InternalSupabase">

type DefaultSchema = DatabaseWithoutInternals[Extract<keyof Database, "public">]

export type Tables<
  DefaultSchemaTableNameOrOptions extends
    | keyof (DefaultSchema["Tables"] & DefaultSchema["Views"])
    | { schema: keyof DatabaseWithoutInternals },
  TableName extends (DefaultSchemaTableNameOrOptions extends {
    schema: keyof DatabaseWithoutInternals
  }
    ? keyof (DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"] &
        DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Views"])
    : never) = never,
> = DefaultSchemaTableNameOrOptions extends {
  schema: keyof DatabaseWithoutInternals
}
  ? (DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"] &
      DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Views"])[TableName] extends {
      Row: infer R
    }
    ? R
    : never
  : DefaultSchemaTableNameOrOptions extends keyof (DefaultSchema["Tables"] &
        DefaultSchema["Views"])
    ? (DefaultSchema["Tables"] &
        DefaultSchema["Views"])[DefaultSchemaTableNameOrOptions] extends {
        Row: infer R
      }
      ? R
      : never
    : never

export type TablesInsert<
  DefaultSchemaTableNameOrOptions extends
    | keyof DefaultSchema["Tables"]
    | { schema: keyof DatabaseWithoutInternals },
  TableName extends (DefaultSchemaTableNameOrOptions extends {
    schema: keyof DatabaseWithoutInternals
  }
    ? keyof DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"]
    : never) = never,
> = DefaultSchemaTableNameOrOptions extends {
  schema: keyof DatabaseWithoutInternals
}
  ? DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"][TableName] extends {
      Insert: infer I
    }
    ? I
    : never
  : DefaultSchemaTableNameOrOptions extends keyof DefaultSchema["Tables"]
    ? DefaultSchema["Tables"][DefaultSchemaTableNameOrOptions] extends {
        Insert: infer I
      }
      ? I
      : never
    : never

export type TablesUpdate<
  DefaultSchemaTableNameOrOptions extends
    | keyof DefaultSchema["Tables"]
    | { schema: keyof DatabaseWithoutInternals },
  TableName extends (DefaultSchemaTableNameOrOptions extends {
    schema: keyof DatabaseWithoutInternals
  }
    ? keyof DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"]
    : never) = never,
> = DefaultSchemaTableNameOrOptions extends {
  schema: keyof DatabaseWithoutInternals
}
  ? DatabaseWithoutInternals[DefaultSchemaTableNameOrOptions["schema"]]["Tables"][TableName] extends {
      Update: infer U
    }
    ? U
    : never
  : DefaultSchemaTableNameOrOptions extends keyof DefaultSchema["Tables"]
    ? DefaultSchema["Tables"][DefaultSchemaTableNameOrOptions] extends {
        Update: infer U
      }
      ? U
      : never
    : never

export type Enums<
  DefaultSchemaEnumNameOrOptions extends
    | keyof DefaultSchema["Enums"]
    | { schema: keyof DatabaseWithoutInternals },
  EnumName extends (DefaultSchemaEnumNameOrOptions extends {
    schema: keyof DatabaseWithoutInternals
  }
    ? keyof DatabaseWithoutInternals[DefaultSchemaEnumNameOrOptions["schema"]]["Enums"]
    : never) = never,
> = DefaultSchemaEnumNameOrOptions extends {
  schema: keyof DatabaseWithoutInternals
}
  ? DatabaseWithoutInternals[DefaultSchemaEnumNameOrOptions["schema"]]["Enums"][EnumName]
  : DefaultSchemaEnumNameOrOptions extends keyof DefaultSchema["Enums"]
    ? DefaultSchema["Enums"][DefaultSchemaEnumNameOrOptions]
    : never

export type CompositeTypes<
  PublicCompositeTypeNameOrOptions extends
    | keyof DefaultSchema["CompositeTypes"]
    | { schema: keyof DatabaseWithoutInternals },
  CompositeTypeName extends (PublicCompositeTypeNameOrOptions extends {
    schema: keyof DatabaseWithoutInternals
  }
    ? keyof DatabaseWithoutInternals[PublicCompositeTypeNameOrOptions["schema"]]["CompositeTypes"]
    : never) = never,
> = PublicCompositeTypeNameOrOptions extends {
  schema: keyof DatabaseWithoutInternals
}
  ? DatabaseWithoutInternals[PublicCompositeTypeNameOrOptions["schema"]]["CompositeTypes"][CompositeTypeName]
  : PublicCompositeTypeNameOrOptions extends keyof DefaultSchema["CompositeTypes"]
    ? DefaultSchema["CompositeTypes"][PublicCompositeTypeNameOrOptions]
    : never

export const Constants = {
  public: {
    Enums: {},
  },
} as const
