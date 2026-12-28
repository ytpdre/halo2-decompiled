/* What the developer switches actually do.

   Written in C++ because the game's own declarations are C++: the effects
   call object_heal and friends straight out of src/, which is why nothing
   under src/ has to change. Only the players alive in the session are
   touched, so a mistake here cannot reach into the level's scripts. */
#include "cheat.h"

#include <stdio.h>
#ifdef __ANDROID__
#include <android/log.h>
#endif

#include <math.h>

/* The host header only declares the pads it keeps on Android, so only
   that build has a stick to read. */
#if defined(__ANDROID__) || defined(PORT_ANDROID_TEST)
#include "../compat/not_x86/app.h"
#endif
#include "damage.h"
#include "globals.h"
#include "campaign_level_completion.h"
#include "level_catalog.h"
#include "object_datum.h"
#include "object_iterator.h"
#include "object_kinds.h"
#include "object_lifecycle.h"
#include "object_transforms.h"
#include "player_datum.h"
#include "player_slot_state.h"
#include "real_math_types.h"
#include "unit_cameras.h"
#include "weapons.h"

/* player_slot_state.h declares the rest of the slot calls but not this one:
   the game's own progress_on_game_finish.cpp declares it where it uses it,
   and so does this file. */
void player_slot_raise_level_reached(long index, long difficulty, long map_id);

namespace
{
const long k_player_slots = 16; /* the game's own player limit */

/* The speed a flying player covers per frame, in world units (about the
   walking speed of a biped, so flying feels like walking through walls). */
const real k_noclip_speed = 0.12f;

/* The sideways push of the left stick, in the same -1..1 range the control
   globals keep the forward push in. The pad sends right as positive and the
   game takes nine thousand counts of dead zone off each axis, so the same
   dead zone is taken here; anything smaller is a stick at rest. */
real stick_sideways(long slot)
{
#if defined(__ANDROID__) || defined(PORT_ANDROID_TEST)
	struct port_pad_state pad = {};
	port_pad_read((unsigned)slot, &pad);
	const real value = (real)pad.left_x / 32767.0f;
	if (value > -0.28f && value < 0.28f)
		return 0.0f;
	return value;
#else
	(void)slot;
	return 0.0f; /* the PC link has no pads to read */
#endif
}

long player_unit(long slot)
{
	if (!g_player_records)
		return NONE;
	s_player_datum *player = (s_player_datum *)(g_player_records->data +
		((slot) & k_player_slot_mask) * sizeof(s_player_datum));
	if (!player)
		return NONE;
	return player->unit_index;
}

/* The reserve a magazine last had while the switch was off, so a shot's
   spending can be put back instead of the magazine being refilled to a
   number of rounds guessed from the tag. */
struct s_ammo_memory
{
	long weapon_index;
	short loaded[k_weapon_magazine_slots];
	short reserve[k_weapon_magazine_slots];
};

const long k_ammo_memory_slots = 64;
s_ammo_memory ammo_memory[k_ammo_memory_slots];

s_ammo_memory *ammo_memory_for(long weapon_index)
{
	for (long memory_index = 0; memory_index < k_ammo_memory_slots; memory_index++)
	{
		if (ammo_memory[memory_index].weapon_index == weapon_index)
			return &ammo_memory[memory_index];
	}
	for (long memory_index = 0; memory_index < k_ammo_memory_slots; memory_index++)
	{
		if (ammo_memory[memory_index].weapon_index == NONE)
		{
			ammo_memory[memory_index].weapon_index = weapon_index;
			return &ammo_memory[memory_index];
		}
	}
	return NULL;
}

bool is_player_unit(long unit_index)
{
	for (long slot = 0; slot < k_player_slots; slot++)
	{
		if (player_unit(slot) == unit_index && unit_index != NONE)
			return true;
	}
	return false;
}

/* The team a unit was placed on, as the object records it. A unit the level
   put on the same side as a player's own unit is a friend: the switch must
   leave squad mates alone, so that a squad mate is never one hit from death
   and the kill-all sweep never turns on the player's own side. */
short unit_team(long unit_index)
{
	s_object_common_datum *unit = (s_object_common_datum *)OBJECT_DATUM_AT(unit_index);
	if (!unit)
		return NONE;
	return unit->owner_team;
}

bool is_friend_unit(long unit_index)
{
	if (unit_index == NONE)
		return false;
	if (is_player_unit(unit_index))
		return true;

	const short team = unit_team(unit_index);
	if (team == NONE)
		return false; /* no side recorded: treat it as a target, not a friend */

	for (long slot = 0; slot < k_player_slots; slot++)
	{
		long own = player_unit(slot);
		if (own == NONE)
			continue;
		if (unit_team(own) == team)
			return true;
	}
	return false;
}

/* Rounds spent by a player's weapon are put back, magazine by magazine, and
   the reserve with them: the same effect the campaign's own cheat had, kept
   working without asking a tag how many rounds a magazine holds. */
void cheat_ammo(void)
{
	static bool memory_cleared = false;
	if (!memory_cleared)
	{
		for (long memory_index = 0; memory_index < k_ammo_memory_slots; memory_index++)
			ammo_memory[memory_index].weapon_index = NONE;
		memory_cleared = true;
	}

	s_object_table_cursor cursor;
	object_iterator_new(&cursor, k_object_weapon_flag, k_object_header_active);

	while (object_advance_walk(&cursor))
	{
		long weapon_index = cursor.object_index;
		s_weapon_firing_view *weapon = (s_weapon_firing_view *)OBJECT_DATUM_AT(weapon_index);
		if (!weapon || !is_player_unit(weapon->unit_index))
			continue;

		s_ammo_memory *memory = ammo_memory_for(weapon_index);
		if (!memory)
			continue;

		for (short magazine_index = 0; magazine_index < k_weapon_magazine_slots; magazine_index++)
		{
			s_weapon_magazine *magazine = &weapon->magazines[magazine_index];
			short loaded = magazine->rounds_loaded;
			short reserve = magazine->rounds_unloaded;

			if (loaded > memory->loaded[magazine_index] ||
				reserve > memory->reserve[magazine_index])
			{
				/* A pickup or a reload went past what was remembered. */
				memory->loaded[magazine_index] = loaded;
				memory->reserve[magazine_index] = reserve;
			}
			else if (loaded < memory->loaded[magazine_index] ||
				reserve < memory->reserve[magazine_index])
			{
				/* The fourth argument is the whole count, magazine
				   included: the call puts what is left of it in the
				   reserve, so passing the reserve alone emptied it. */
				weapon_magazine_set_rounds(weapon_index,
					memory->loaded[magazine_index], magazine_index,
					(short)(memory->loaded[magazine_index] + memory->reserve[magazine_index]));
			}
		}
	}
}

/* Every unit that is not a player's is killed outright, which is what the
   panel's Kill all says. */
void cheat_kill_all(void)
{
	s_object_table_cursor cursor;
	object_iterator_new(&cursor, k_object_unit_mask | k_object_creature_flag, k_object_header_active);

	while (object_advance_walk(&cursor))
	{
		long object_index = cursor.object_index;
		if (is_friend_unit(object_index))
			continue;
		damage_force_object_death(object_index);
	}
}

/* Flies a player where they aim: the sticks move the camera's way, including
   up and down, and the position is set in place of walking, so walls are not
   in the way. */
void cheat_noclip(void)
{
	if (!g_player_control_globals)
		return;

	/* Only the local users have an entry in the control globals, so the walk
	   stops at the table's own size instead of the game's player limit. */
	const long entry_count = (long)(sizeof(g_player_control_globals->entries) /
		sizeof(g_player_control_globals->entries[0]));

	for (long slot = 0; slot < entry_count; slot++)
	{
		long unit = player_unit(slot);
		if (unit == NONE)
			continue;

		real forward_amount = 0.0f;
		real strafe_amount = 0.0f;
		{
			/* g_player_control_globals->entries[slot]: the movement the pad
			   asked for this frame, at the offset the view keeps it. */
			s_player_control_view *entry = &g_player_control_globals->entries[slot];
			forward_amount = *(real *)((byte *)entry + 0x18);
			/* The globals keep the forward push but not the sideways one, so
			   the sideways push is read from the pad itself. */
			strafe_amount = stick_sideways(slot);
		}

		if ((forward_amount > -0.001f && forward_amount < 0.001f) &&
			(strafe_amount > -0.001f && strafe_amount < 0.001f))
			continue;

		point3f position;
		vector3f forward;
		camera_get_first_person_view(unit, &position, &forward);

		/* Right is the camera's forward across the world's up (the game is
		   z-up), so strafing stays level while forward follows the pitch. */
		vector3f right;
		right.i = forward.j * 1.0f - forward.k * 0.0f;
		right.j = forward.k * 0.0f - forward.i * 1.0f;
		right.k = 0.0f;
		real right_length = right.i * right.i + right.j * right.j;
		if (right_length > 0.000001f)
		{
			real inverse = 1.0f / sqrtf(right_length);
			right.i *= inverse;
			right.j *= inverse;
		}
		else
			right.i = right.j = 0.0f;

		position.x += (forward.i * forward_amount + right.i * strafe_amount) * k_noclip_speed;
		position.y += (forward.j * forward_amount + right.j * strafe_amount) * k_noclip_speed;
		position.z += (forward.k * forward_amount) * k_noclip_speed;

		object_set_position_and_axes(unit, &position, NULL, NULL, NULL, true);
	}
}

/* Every unit that is not a player's is left one step from death: the model's
   vitality maxima are replaced with numbers small enough that any hit ends
   the fight, which is the closest the port can come to scaling the player's
   own damage without hooking the damage table. */
void cheat_one_hit(void)
{
	s_object_table_cursor cursor;
	object_iterator_new(&cursor, k_object_unit_mask | k_object_creature_flag, k_object_header_active);

	while (object_advance_walk(&cursor))
	{
		long object_index = cursor.object_index;
		if (is_friend_unit(object_index))
			continue;

		real body_maximum = 0.5f;
		real shield_maximum = 0.1f;
		object_set_vitality_limits(object_index, &body_maximum, &shield_maximum);
	}
}
}

/* Where the engine keeps a unit's active camouflage: the flag word and the two
   real values that follow it, in the same object the engine's effect code uses. */
const long k_unit_camo_state = 0x134;
const long k_unit_camo_strength = 0x2b0;
const long k_unit_camo_fade_rate = 0x2b8;

/* Holds the player's camouflage at full strength so enemies lose track of them.
   The engine would normally fade camouflage out within four seconds, so the fade
   rate is pinned to zero as well. The values are only written when the strength
   field already reads like a camouflage value, which keeps a wrong offset from
   trampling anything else. */
void cheat_camo(void)
{
	for (long slot = 0; slot < k_player_slots; slot++)
	{
		const long unit = player_unit(slot);
		if (unit == NONE)
			continue;

		byte *object = (byte *)OBJECT_DATUM_AT(unit);
		const real strength = *(real *)(object + k_unit_camo_strength);
		if (!(strength >= 0.0f && strength <= 1.0f))
			continue;

		*(dword *)(object + k_unit_camo_state) |= 1u << 3; /* has_active_camouflage */
		*(real *)(object + k_unit_camo_strength) = 1.0f;
		*(real *)(object + k_unit_camo_fade_rate) = 0.0f;
	}
}

extern "C" void port_cheat_apply(unsigned mask, unsigned turned_on, unsigned turned_off)
{
	(void)turned_off;

	if (mask == 0)
	{
		/* Switched off: forget what the magazines held, so a later game is
		   read afresh rather than being put back to an old map's numbers. */
		for (long memory_index = 0; memory_index < k_ammo_memory_slots; memory_index++)
			ammo_memory[memory_index].weapon_index = NONE;
		return;
	}

	for (long slot = 0; slot < k_player_slots; slot++)
	{
		long unit = player_unit(slot);
		if (unit == NONE)
			continue;

		/* Health: healing every frame holds the body at full and keeps the
		   shield charging, the same way a picked up health pack would. */
		if (mask & PORT_CHEAT_HEALTH)
			object_heal(unit);

		/* Shield: the overcharge the campaign hands out for overshields. */
		if (mask & PORT_CHEAT_SHIELD)
			object_start_shield_overcharge(unit);
	}

	if (mask & PORT_CHEAT_AMMO)
		cheat_ammo();

	if (mask & PORT_CHEAT_KILL_ALL)
		cheat_kill_all();

	if (mask & PORT_CHEAT_ONE_HIT)
		cheat_one_hit();

	if (mask & PORT_CHEAT_NOCLIP)
		cheat_noclip();

	if (mask & PORT_CHEAT_CAMO)
		cheat_camo();

	/* Skipping is an action, not a state: it is taken once, when the button
	   is turned on, so holding the switch does not run through the campaign. */
	if (turned_on & PORT_CHEAT_SKIP_LEVEL)
		campaign_advance_to_next_map();
}

/* ---- the automatic full unlock ----

   The campaign's own idea of progress is per profile: furthest_levels[difficulty]
   holds the last map reached on each difficulty, and the level lists show
   everything up to one past the furthest any signed-in profile reached (see
   the campaign and custom game map lists in src/profile_and_variant_screens.cpp).
   So the unlock writes the last campaign map into every profile the port can
   write, which lists the whole campaign and, in passing, every custom game map.
   The profile writer the campaign itself uses is called, so the change is a
   real save and not a value patched into memory. */

/* The progress writer and the campaign's last map come from the game's own
   declarations below. */

namespace
{
/* The four controller slots the profile system keeps files for. */
const long k_unlock_slots = 4;

/* The main campaign, the one the level list shows. */
const long k_unlock_campaign = 1;

/* The four difficulties a profile records. */
const long k_unlock_difficulties = 4;

/* The profile is read every so many frames instead of every frame: the check
   walks a copy of it, and one write per profile is all it ever takes. */
const unsigned k_unlock_interval = 20;

/* Brings one slot's profile up to last_map on every difficulty. A slot without
   a profile file (a guest, or an empty controller) is left alone, because the
   game only keeps progress for profiles it can write. */
void unlock_slot(long slot, long last_map, bool *wrote)
{
	long best_map = NONE;
	long best_difficulty = NONE;

	player_slot_get_furthest_level(slot, &best_map, &best_difficulty);
	if (best_map == NONE || best_map >= last_map)
		return;

	for (long difficulty = 0; difficulty < k_unlock_difficulties; difficulty++)
		player_slot_raise_level_reached(slot, difficulty, last_map);

	*wrote = true;
}
}

extern "C" void port_autounlock_tick(void)
{
	static unsigned frames;
	static bool announced = false;
	bool wrote = false;

	if (frames++ % k_unlock_interval != 0)
		return;

	long last_map = level_last_campaign_map(k_unlock_campaign);
	if (last_map == NONE)
		return;

	for (long slot = 0; slot < k_unlock_slots; slot++)
		unlock_slot(slot, last_map, &wrote);

	if (wrote && !announced)
	{
		announced = true;
#ifdef __ANDROID__
		__android_log_print(ANDROID_LOG_INFO, "halo2-port",
			"unlock: profile progress set to the last map %ld", last_map);
#endif
	}
}
