      setOnClickListener {
        val service = MinecraftAutoService.instance ?: return@setOnClickListener
        if (service.isRunning) {
          service.stop()
          isMinimizedToBubble = false
          hideBubble()
          refreshFormattedText()
          showLargeOverlay()
          refreshNextRankButtonStyle()
        } else {
          isMinimizedToBubble = true
          hideLargeOverlay()
          showBubble()
          refreshNextRankButtonStyle()
          service.onStatus = { status ->
            if (status == "Completed" || status == "Stopped") {
              handler.postDelayed({
                isMinimizedToBubble = false
                hideBubble()
                refreshFormattedText()
                showLargeOverlay()
                refreshNextRankButtonStyle()
              }, 350L)
            }
          }
          service.start()
        }
      }
