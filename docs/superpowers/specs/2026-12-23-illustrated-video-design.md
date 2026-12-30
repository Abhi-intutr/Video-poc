# Illustrated video without the AI video model

**Intent:** make a video of about 60 seconds from the scene illustrations and the ElevenLabs voice, with no AI video model. This removes the 15-second limit and the video model's cost.

**Goals**
- A "Make 60-second video" button on the Production page. It uses the approved script and creates whichever of the pictures or voice is missing.
- Each picture stays up while its scene is spoken, with a slow zoom and a soft fade to the next.
- The script's short on-screen text appears over each picture.
- The result is an MP4 to play and download.
- The script word cap rises from 120 to 140, so the voice can get closer to 60 seconds.

**Non-goals:** moving characters, Hindi video, music, replacing the 15-second Omni video (it stays as a separate option).

**Constraints:** Gemini still writes and checks the script and draws the pictures. Rendering uses the ffmpeg already bundled through JAVE. The video is as long as the voice.

**Approaches**
1. Drop only the AI video model (picked): keeps fact checking; only the video step changes.
2. No AI text or pictures: the user types the script and uploads pictures. More work per video and no AI fact check.

**Builder's calls:** 1280x720, 25 fps, H.264/AAC. Scene times come from ElevenLabs timestamps. A voice saved before this feature has no timestamps, so it is voiced again once.
