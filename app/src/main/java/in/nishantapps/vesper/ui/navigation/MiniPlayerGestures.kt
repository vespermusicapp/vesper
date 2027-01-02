package `in`.nishantapps.vesper.ui.navigation

import `in`.nishantapps.vesper.ui.player.PlayerGesture

internal fun miniGesture(direction:PlayerGesture?):PlayerGesture?=when(direction) {
    PlayerGesture.NEXT->PlayerGesture.MINI_NEXT
    PlayerGesture.PREVIOUS->PlayerGesture.MINI_PREVIOUS
    PlayerGesture.MINIMIZE->PlayerGesture.DISMISS
    PlayerGesture.EXPAND->PlayerGesture.EXPAND
    else->null
}
