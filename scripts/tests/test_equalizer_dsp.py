"""Runs the actual portable native DSP with a Linux C compiler; no Apple audio claims."""
import ctypes as c
import math
from pathlib import Path
import subprocess
import tempfile
import unittest
ROOT = Path(__file__).resolve().parents[2]

class DSPTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp=tempfile.TemporaryDirectory()
        path=Path(cls.tmp.name)/'eq.so'
        subprocess.run(['cc','-std=c11','-O2','-Wall','-Wextra','-Werror','-shared','-fPIC',
                        str(ROOT/'iosApp/Limusic/Audio/LiEqualizerDSP.c'),'-lm','-o',str(path)],check=True)
        cls.lib=c.CDLL(str(path))
        for name in ('LiEQCreate',): getattr(cls.lib,name).restype=c.c_void_p
        cls.lib.LiEQConfigure.argtypes=[c.c_void_p,c.POINTER(c.c_double),c.c_double]
        cls.lib.LiEQSetLoudness.argtypes=[c.c_void_p,c.c_double]
        cls.lib.LiEQPrepare.argtypes=[c.c_void_p,c.c_double,c.c_uint]
        cls.lib.LiEQSample.argtypes=[c.c_void_p,c.c_float,c.c_uint]; cls.lib.LiEQSample.restype=c.c_float
        cls.lib.LiEQProcessFrame.argtypes=[c.c_void_p,c.POINTER(c.c_float),c.c_uint]
        for name in ('LiEQReset','LiEQRelease','LiEQBeginBuffer','LiEQStatus'):
            getattr(cls.lib,name).argtypes=[c.c_void_p]
    @classmethod
    def tearDownClass(cls): cls.tmp.cleanup()
    def setUp(self):
        self.dsp=self.lib.LiEQCreate(); self.assertTrue(self.dsp)
        self.addCleanup(self.lib.LiEQRelease,self.dsp)
    def configure(self,bands=None,preamp=0,rate=48000,channels=1):
        gains=(c.c_double*10)(*(bands or [0]*10))
        self.lib.LiEQConfigure(self.dsp,gains,preamp)
        self.assertEqual(self.lib.LiEQPrepare(self.dsp,rate,channels),1)
    def amplitude(self,freq,rate=48000):
        power=0; count=0
        for sample in range(rate):
            x=0.1*math.sin(2*math.pi*freq*sample/rate)
            y=self.lib.LiEQSample(self.dsp,x,0)
            if sample>rate//2: power+=y*y; count+=1
        return math.sqrt(power/count)
    def test_flat_bypass_and_channel_independence(self):
        self.configure(channels=2)
        for x in (0,0.2,-0.5,0.9):
            self.assertAlmostEqual(self.lib.LiEQSample(self.dsp,x,0),x,places=6)
            self.assertAlmostEqual(self.lib.LiEQSample(self.dsp,0,1),0,places=6)
    def test_all_ten_band_centres_match_gain_at_44_and_48k(self):
        for rate in (44100,48000):
            for band,freq in enumerate((31,62,125,250,500,1000,2000,4000,8000,16000)):
                for gain in (-6,6):
                    gains=[0]*10; gains[band]=gain
                    self.configure(gains,rate=rate)
                    db=20*math.log10(self.amplitude(freq,rate)/(0.1/math.sqrt(2)))
                    self.assertAlmostEqual(db,gain,delta=0.15)
    def test_preamp_headroom_clipping_and_invalid_input(self):
        self.configure(preamp=-6)
        self.assertAlmostEqual(self.lib.LiEQSample(self.dsp,0.2,0),0.2*10**(-6/20),places=6)
        self.assertEqual(self.lib.LiEQSample(self.dsp,float('nan'),0),0)
        self.configure(preamp=20)
        self.assertEqual(self.lib.LiEQSample(self.dsp,0.9,0),1)
    def test_nyquist_and_invalid_format(self):
        gains=[0]*10; gains[-1]=12
        self.configure(gains,rate=22050)
        self.assertAlmostEqual(self.lib.LiEQSample(self.dsp,0.2,0),0.2,places=6)
        self.assertEqual(self.lib.LiEQPrepare(self.dsp,48000,9),0)
        self.assertEqual(self.lib.LiEQStatus(self.dsp),-1)
    def test_setting_change_is_smoothed_and_stereo_coherent(self):
        self.configure(channels=2)
        gains=(c.c_double*10)(*([0]*10))
        self.lib.LiEQConfigure(self.dsp,gains,-6); self.lib.LiEQBeginBuffer(self.dsp)
        first=self.lib.LiEQSample(self.dsp,0.2,0)
        self.assertGreater(first,0.19)
        self.assertAlmostEqual(first,self.lib.LiEQSample(self.dsp,0.2,1),places=6)
        for _ in range(1000):
            a=self.lib.LiEQSample(self.dsp,0.2,0); b=self.lib.LiEQSample(self.dsp,0.2,1)
            self.assertAlmostEqual(a,b,places=6)
        self.assertAlmostEqual(a,0.2*10**(-6/20),places=5)

    def process_frame(self,values):
        frame=(c.c_float*len(values))(*values)
        self.lib.LiEQProcessFrame(self.dsp,frame,len(values))
        return list(frame)
    def set_loudness(self,gain):
        self.lib.LiEQSetLoudness(self.dsp,gain)
    def test_loudness_gain_turns_song_down_or_passes_through(self):
        self.configure(channels=2)
        self.set_loudness(0.5); self.lib.LiEQBeginBuffer(self.dsp)
        out=self.process_frame([0.2,-0.4])
        self.assertAlmostEqual(out[0],0.1,places=5); self.assertAlmostEqual(out[1],-0.2,places=5)
        self.set_loudness(0.0); self.lib.LiEQBeginBuffer(self.dsp)
        out=self.process_frame([0.2,-0.4])
        self.assertEqual(out,[0.0,0.0])
        self.set_loudness(1.0); self.lib.LiEQBeginBuffer(self.dsp)
        out=self.process_frame([0.2,-0.4])
        self.assertAlmostEqual(out[0],0.2,places=6); self.assertAlmostEqual(out[1],-0.4,places=6)
    def test_loudness_gain_ignores_invalid_and_clamps_large_values(self):
        self.configure(channels=1)
        for gain in (float('nan'), -2.0):
            self.set_loudness(gain); self.lib.LiEQBeginBuffer(self.dsp)
            self.assertAlmostEqual(self.process_frame([0.25])[0],0.25,places=6)
        self.set_loudness(100.0); self.lib.LiEQBeginBuffer(self.dsp)
        self.assertAlmostEqual(self.process_frame([0.1])[0],0.8,places=5)
    def test_limiter_attacks_instantly_limits_shared_and_releases_slowly(self):
        self.configure(channels=2)
        self.set_loudness(2.0); self.lib.LiEQBeginBuffer(self.dsp)
        # Peak 0.9 * 2 = 1.8: instantly brought to full scale, both channels held together even
        # though only the right one is loud.
        out=self.process_frame([0.05,0.9])
        self.assertAlmostEqual(out[1],1.0,places=5)
        # With one shared reduction the quiet left side is 0.05 * 2 * (1/1.8), not 0.1.
        self.assertAlmostEqual(out[0],0.05*2/1.8,places=4)
        # The release is 0.1 s: one quiet frame later the reduction is still nearly all there.
        out=self.process_frame([0.1,-0.1])
        self.assertAlmostEqual(out[0],out[1]*-1,places=6)
        self.assertGreater(out[0],0.11); self.assertLess(out[0],0.12)
        # After ~0.4 s of quiet frames the reduction has decayed to almost none.
        for _ in range(20000): out=self.process_frame([0.1,-0.1])
        self.assertGreater(out[0],0.19); self.assertLess(out[0],0.2)
        # Turn-down (gain <= 1) does not touch the limiter or clip.
        self.set_loudness(0.5); self.lib.LiEQBeginBuffer(self.dsp)
        out=self.process_frame([0.4,-0.4])
        self.assertAlmostEqual(out[0],0.2,places=5)

if __name__=='__main__': unittest.main()
