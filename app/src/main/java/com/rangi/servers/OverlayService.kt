      setOnClickListener {
        val service = MinecraftAutoService.instance
        if (service != null) {
          if (service.isRunning) {
            service.stop()
          } else {
            service.start()
          }
          refreshNextRankButtonStyle()
        }
      }
