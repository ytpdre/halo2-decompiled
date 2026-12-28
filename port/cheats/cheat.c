/* The shared session header asks for timespec, so ask for POSIX first. */
#ifndef _POSIX_C_SOURCE
#define _POSIX_C_SOURCE 200809L
#endif

/* The switches the developer panel turns on. This side only reads the mask
   the host keeps in the session both halves share; the effects live in
   cheat_effects.cpp, where the game's own structures are in reach. */
#include <stdio.h>

#include "cheat.h"
#include "../compat/not_x86/app_internal.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

static unsigned cheat_applied;

/* The full unlock's switch lives in the host session, beside the cheat mask
   (port/compat/not_x86/app.c), because the bridge library can only reach the
   shared object's own symbols. It starts switched on: a fresh install lists
   every campaign level and every custom game map. The game's side reads it
   from the session it already shares; the PC link keeps no session, so there
   the switch stays in this file. */
#if defined(__ANDROID__) || defined(PORT_ANDROID_TEST)
static int unlock_on(void)
{
	pthread_mutex_lock(&session->input);
	int on = session->auto_unlock;
	pthread_mutex_unlock(&session->input);
	return on;
}
#else
static int auto_unlock = 1;
static int unlock_on(void) { return auto_unlock; }
#endif

static const char *const cheat_names[] = {
	"god mode", "infinite shield", "infinite ammo", "one hit kill",
	"noclip", "kill all", "skip level", "active camouflage"
};

static unsigned cheat_mask(void)
{
#if defined(__ANDROID__) || defined(PORT_ANDROID_TEST)
	unsigned mask;
	pthread_mutex_lock(&session->input);
	mask = session->cheats;
	pthread_mutex_unlock(&session->input);
	return mask;
#else
	return 0; /* the PC link has no pads or switches to read */
#endif
}

void port_cheat_tick(void)
{
	unsigned mask = cheat_mask();
	unsigned turned_on = mask & ~cheat_applied;
	unsigned turned_off = cheat_applied & ~mask;
	unsigned bit;

	/* The full unlock runs before the switches are read, so the levels are
	   already listed the first time a menu is built. */
	if (unlock_on())
		port_autounlock_tick();

	if (mask == cheat_applied)
	{
		/* Steady state still needs the frame to run, so pass the mask on. */
		port_cheat_apply(mask, 0, 0);
		return;
	}

	for (bit = 0; bit < sizeof(cheat_names) / sizeof(cheat_names[0]); bit++)
	{
		if (turned_on & (1u << bit))
		{
#ifdef __ANDROID__
			__android_log_print(ANDROID_LOG_INFO, "halo2-port", "cheat: %s on", cheat_names[bit]);
#else
			fprintf(stderr, "cheat: %s on\n", cheat_names[bit]);
#endif
		}
		else if (turned_off & (1u << bit))
		{
#ifdef __ANDROID__
			__android_log_print(ANDROID_LOG_INFO, "halo2-port", "cheat: %s off", cheat_names[bit]);
#else
			fprintf(stderr, "cheat: %s off\n", cheat_names[bit]);
#endif
		}
	}

	port_cheat_apply(mask, turned_on, turned_off);
	cheat_applied = mask;
}
