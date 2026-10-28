import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.BufferUtils;
import java.nio.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import static org.lwjgl.opengl.GL33.*;

/** Exercises the exact production GLSL in a hidden context, with pixel assertions. Not a full-game test. */
public final class PeekShaderSmoke {
    static final int SIZE=128;
    static Path shaders;
    public static void main(String[] args) throws Exception {
        shaders=Path.of(args[0]);
        if(!GLFW.glfwInit())throw new AssertionError("GLFW unavailable");
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,3);
        long window=GLFW.glfwCreateWindow(SIZE,SIZE,"Hidden Reality peek shader test",0,0);
        if(window==0)throw new AssertionError("Hidden OpenGL context unavailable");
        try {
            GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();
            int scene=program("peek_scene"),portal=program("peek_window");
            int[] first=target(),second=target();
            int white=texture(255,255,255),magenta=texture(255,0,255);
            glViewport(0,0,SIZE,SIZE);glDisable(GL_CULL_FACE);glEnable(GL_DEPTH_TEST);
            glBindFramebuffer(GL_FRAMEBUFFER,first[0]);clear(0,0,0);
            glUseProgram(scene);matrix(scene,"ModelViewMat");matrix(scene,"ProjMat");
            glUniform1f(glGetUniformLocation(scene,"AlphaCutoff"),.1f);
            glUniform4f(glGetUniformLocation(scene,"ClipPlane"),1,0,0,0);
            glUniform3f(glGetUniformLocation(scene,"Eye"),0,0,0);
            glUniform4f(glGetUniformLocation(scene,"PreviewFog"),0,0,0,100);
            glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,white);glUniform1i(glGetUniformLocation(scene,"Sampler2"),2);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,magenta);glUniform1i(glGetUniformLocation(scene,"Sampler0"),0);
            quad(scene,-1,-1,1,1,0);
            pixel(32,64,0,0,0,"clip plane rejects near side");
            pixel(96,64,255,0,255,"far side rendered");
            // Foliage mip samples may have fractional alpha. Cutout must not blend blue sky through them.
            int leaves=texture(0,255,0,128);
            // Reproduce the old path, not just the fixed output: fractional-alpha foliage
            // blended over daylight sky produces blue even without distance fog.
            clear(0,0,1);glBindTexture(GL_TEXTURE_2D,leaves);
            glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
            quad(scene,-1,-1,1,1,0);
            pixel(96,64,0,128,127,"old blended foliage reproduces daylight blue contamination");
            clear(0,0,1);glBindTexture(GL_TEXTURE_2D,leaves);glDisable(GL_BLEND);
            quad(scene,-1,-1,1,1,0);
            pixel(96,64,0,255,0,"cutout foliage stays green over blue sky");
            clear(.02f,.03f,.08f);quad(scene,-1,-1,1,1,0);
            pixel(96,64,0,255,0,"cutout foliage color is also independent of night sky");
            int holes=texture(0,255,0,0);clear(0,0,1);glBindTexture(GL_TEXTURE_2D,holes);
            quad(scene,-1,-1,1,1,0);pixel(96,64,0,0,255,"fully transparent foliage holes remain open");
            glUniform1f(glGetUniformLocation(scene,"AlphaCutoff"),.5f);
            int faintLeaves=texture(0,255,0,96);clear(0,0,1);
            quad(scene,-1,-1,1,1,0);pixel(96,64,0,0,255,"mipped foliage uses vanilla 0.5 threshold");
            glUniform1f(glGetUniformLocation(scene,"AlphaCutoff"),.1f);clear(0,0,1);
            quad(scene,-1,-1,1,1,0);pixel(96,64,0,255,0,"non-mipped cutout keeps vanilla 0.1 threshold");
            glDeleteTextures(faintLeaves);
            // Interpolated Minecraft lightmap UVs must not truncate to the next integer texel.
            glActiveTexture(GL_TEXTURE2);int gradient=texture(0,0,0);
            var gradientPixels=BufferUtils.createByteBuffer(16*16*4);
            for(int y=0;y<16;y++)for(int x=0;x<16;x++)gradientPixels.put((byte)(x*16)).put((byte)(y*16)).put((byte)128).put((byte)255);
            gradientPixels.flip();glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,16,16,0,GL_RGBA,GL_UNSIGNED_BYTE,gradientPixels);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,white);
            int lightUv=glGetAttribLocation(scene,"UV2");glVertexAttribI2i(lightUv,16,16);
            clear(0,0,0);quad(scene,-1,-1,1,1,0);pixel(96,64,8,8,128,"lightmap matches native half-texel interpolation");
            glVertexAttribI2i(lightUv,0,0);glActiveTexture(GL_TEXTURE2);glBindTexture(GL_TEXTURE_2D,white);glDeleteTextures(gradient);glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D,magenta);
            batchVisibility(scene);
            // Regression: 16 blocks was both the mesh cutoff and a hard blue fog wall.
            // Draw surfaces 48 and 100 blocks away using the production shader and a 192-block view.
            glUniform4f(glGetUniformLocation(scene,"ClipPlane"),0,0,0,1);
            glUniform4f(glGetUniformLocation(scene,"PreviewFog"),0,0,1,192);
            glUniformMatrix4fv(glGetUniformLocation(scene,"ProjMat"),false,
                    new float[]{.01f,0,0,0,0,.01f,0,0,0,0,.005f,0,0,0,0,1});
            for(float distance:new float[]{48,100}) {
                clear(0,0,1);quad(scene,-100,-100,100,100,-distance);
                pixel(64,64,255,0,255,"distant terrain retains texture at "+distance+" blocks");
            }
            // Production optimization: scissored clear and rendering preserve untouched pixels,
            // while projective sampling stays in full-resolution screen coordinates.
            clear(0,1,0);matrix(scene,"ProjMat");
            glEnable(GL_SCISSOR_TEST);glScissor(14,14,100,100);
            clear(0,0,0);
            glUniform4f(glGetUniformLocation(scene,"ClipPlane"),1,0,0,0);
            glUniform4f(glGetUniformLocation(scene,"PreviewFog"),0,0,0,100);
            quad(scene,-1,-1,1,1,0);
            glDisable(GL_SCISSOR_TEST);
            pixel(5,64,0,255,0,"scissored clear/draw preserves pixels outside aperture");
            pixel(90,50,255,0,255,"scissored scene retains native-resolution sampling");
            glBindFramebuffer(GL_FRAMEBUFFER,second[0]);clear(0,0,1);
            // A closer opaque obstruction must prevent the portal from appearing over it.
            glEnable(GL_SCISSOR_TEST);glScissor(76,76,22,22);glClearColor(0,1,0,1);glClearDepth(.1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);glDisable(GL_SCISSOR_TEST);glClearDepth(1);
            glUseProgram(portal);matrix(portal,"ModelViewMat");matrix(portal,"ProjMat");
            glUniform2f(glGetUniformLocation(portal,"Viewport"),SIZE,SIZE);
            glUniform1i(glGetUniformLocation(portal,"Sampler0"),0);glBindTexture(GL_TEXTURE_2D,first[1]);
            quad(portal,-.75f,-.75f,.75f,.75f,0);
            pixel(5,64,0,0,255,"outside aperture unchanged");
            pixel(35,64,0,0,0,"inside uses clipped alternate scene");
            pixel(90,50,255,0,255,"projective sampling preserves scene coordinates");
            pixel(84,84,0,255,0,"foreground occludes window");
            try(var visibility=new com.reality.neoforge.client.peek.PeekOcclusion()){
                glColorMask(false,false,false,false);glDepthMask(false);
                // The entire aperture lies behind the depth=.1 foreground square set above.
                Runnable hidden=()->quad(portal,.22f,.22f,.45f,.45f,0);
                if(!visibility.test(1,hidden))throw new AssertionError("Unknown visibility must render conservatively");
                glFinish(); // Test only: production never waits for query results.
                if(visibility.test(1,hidden))throw new AssertionError("Opaque foreground should reject the hidden aperture");
                if(!visibility.test(2,()->quad(portal,-.4f,-.4f,0,0,-.5f)))
                    throw new AssertionError("Camera/world invalidation must discard old hidden result");
                glFinish();
                if(!visibility.test(2,()->quad(portal,-.4f,-.4f,0,0,-.5f)))
                    throw new AssertionError("Visible aperture must resume rendering");
            }finally{glColorMask(true,true,true,true);glDepthMask(true);}
            glViewport(0,0,64,64);glUniform2f(glGetUniformLocation(portal,"Viewport"),64,64);
            clear(0,0,1);quad(portal,-.75f,-.75f,.75f,.75f,0);
            pixel(44,24,255,0,255,"resized viewport");
            glViewport(0,0,SIZE,SIZE);glUniform2f(glGetUniformLocation(portal,"Viewport"),SIZE,SIZE);
            clear(0,0,1);quad(portal,-.75f,-.75f,.75f,.75f,0);
            ByteBuffer pixels=BufferUtils.createByteBuffer(SIZE*SIZE*4);glReadPixels(0,0,SIZE,SIZE,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
            BufferedImage image=new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++){int i=(y*SIZE+x)*4;image.setRGB(x,SIZE-y-1,((pixels.get(i)&255)<<16)|((pixels.get(i+1)&255)<<8)|(pixels.get(i+2)&255));}
            var out=Path.of(args[1]);Files.createDirectories(out.getParent());ImageIO.write(image,"png",out.toFile());
            timepieceShader(first[1],second[0]);
            if(glGetError()!=GL_NO_ERROR)throw new AssertionError("OpenGL error");
            System.out.println("PASS real OpenGL: both production shaders compile/link, selected batch index offsets, cutout foliage without blue bleed, terrain at 48/100 blocks, clip plane, scissor, aperture isolation, projective sampling, foreground depth occlusion, viewport resize. GPU: "+glGetString(GL_RENDERER));
        } finally {GLFW.glfwDestroyWindow(window);GLFW.glfwTerminate();}
    }
    static void clear(float r,float g,float b){glClearColor(r,g,b,1);glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);}
    static void timepieceShader(int sceneTexture,int framebuffer)throws Exception {
        int program=program("peek_timepiece");
        glBindFramebuffer(GL_FRAMEBUFFER,framebuffer);glViewport(0,0,SIZE,SIZE);clear(0,0,1);
        glUseProgram(program);matrix(program,"ModelViewMat");matrix(program,"ProjMat");
        glUniform2f(glGetUniformLocation(program,"Viewport"),SIZE,SIZE);
        glActiveTexture(GL_TEXTURE0);int mask=texture(255,0,255,4);
        glUniform1i(glGetUniformLocation(program,"Sampler0"),0);
        glActiveTexture(GL_TEXTURE1);glBindTexture(GL_TEXTURE_2D,sceneTexture);
        glUniform1i(glGetUniformLocation(program,"PeekScene"),1);
        quad(program,-.75f,-.75f,.75f,.75f,0);
        pixel(90,50,255,0,255,"timepiece samples alternate framebuffer, not its glass texture");
        pixel(35,64,0,0,0,"timepiece screen projection keeps opposite scene region distinct");
        pixel(5,64,0,0,255,"timepiece leaves outside pixels unchanged");
        clear(0,0,1);glActiveTexture(GL_TEXTURE0);int transparent=texture(255,0,255,0);
        quad(program,-.75f,-.75f,.75f,.75f,0);
        pixel(90,50,0,0,255,"transparent pane silhouette must discard scene");
        clear(0,0,1);int metal=texture(100,91,67,255);
        quad(program,-.75f,-.75f,.75f,.75f,0);
        pixel(90,50,100,91,67,"opaque metal seam remains visible over the alternate scene");
        glDeleteTextures(metal);
        glDeleteTextures(mask);glDeleteTextures(transparent);glDeleteProgram(program);
        System.out.println("PASS timepiece production shader: scene sampler, projective coordinates, alpha mask and outside isolation");
    }
    static void batchVisibility(int program){
        int vao=glGenVertexArrays(),vbo=glGenBuffers(),ebo=glGenBuffers();
        glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,vbo);
        float[] vertices=new float[3*4*5];
        for(int section=0;section<3;section++){
            float x=-.9f+section*.6f;
            float[] quad={x,-.5f,0,0,0,x+.4f,-.5f,0,1,0,x+.4f,.5f,0,1,1,x,.5f,0,0,1};
            System.arraycopy(quad,0,vertices,section*20,20);
        }
        glBufferData(GL_ARRAY_BUFFER,vertices,GL_STATIC_DRAW);
        int pos=glGetAttribLocation(program,"Position"),uv=glGetAttribLocation(program,"UV0"),color=glGetAttribLocation(program,"Color");
        glEnableVertexAttribArray(pos);glVertexAttribPointer(pos,3,GL_FLOAT,false,20,0);
        glEnableVertexAttribArray(uv);glVertexAttribPointer(uv,2,GL_FLOAT,false,20,12);
        glVertexAttrib4f(color,1,1,1,1);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,ebo);
        int[] indices=new int[18];
        for(int section=0;section<3;section++)for(int j=0;j<6;j++)indices[section*6+j]=section*4+new int[]{0,1,2,2,3,0}[j];
        glUniform4f(glGetUniformLocation(program,"ClipPlane"),0,0,0,1);
        for(boolean wide:new boolean[]{false,true}){
            if(wide)glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices,GL_STATIC_DRAW);
            else{short[] small=new short[18];for(int i=0;i<18;i++)small[i]=(short)indices[i];glBufferData(GL_ELEMENT_ARRAY_BUFFER,small,GL_STATIC_DRAW);}
            int stride=wide?4:2;
            try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
                clear(0,0,1);
                glMultiDrawElements(GL_TRIANGLES,stack.ints(6,6),wide?GL_UNSIGNED_INT:GL_UNSIGNED_SHORT,stack.pointers(0L,12L*stride));
                pixel(20,64,255,0,255,"first visible section in batch");
                pixel(60,64,0,0,255,"cached but unselected section omitted");
                pixel(96,64,255,0,255,"last visible section uses correct index byte offset");
            }
        }
        glDeleteBuffers(ebo);glDeleteBuffers(vbo);glDeleteVertexArrays(vao);
    }
    static int shader(String name,int type)throws Exception{int s=glCreateShader(type);glShaderSource(s,Files.readString(shaders.resolve(name)));glCompileShader(s);if(glGetShaderi(s,GL_COMPILE_STATUS)==0)throw new AssertionError(glGetShaderInfoLog(s));return s;}
    static int program(String name)throws Exception{int p=glCreateProgram();glAttachShader(p,shader(name+".vsh",GL_VERTEX_SHADER));glAttachShader(p,shader(name+".fsh",GL_FRAGMENT_SHADER));glLinkProgram(p);if(glGetProgrami(p,GL_LINK_STATUS)==0)throw new AssertionError(glGetProgramInfoLog(p));return p;}
    static void matrix(int p,String name){glUniformMatrix4fv(glGetUniformLocation(p,name),false,new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1});}
    static int texture(int r,int g,int b){return texture(r,g,b,255);}
    static int texture(int r,int g,int b,int a){int t=glGenTextures();glBindTexture(GL_TEXTURE_2D,t);ByteBuffer data=BufferUtils.createByteBuffer(16*16*4);for(int i=0;i<256;i++)data.put((byte)r).put((byte)g).put((byte)b).put((byte)a);data.flip();glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,16,16,0,GL_RGBA,GL_UNSIGNED_BYTE,data);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);return t;}
    static int[] target(){int f=glGenFramebuffers(),t=glGenTextures(),d=glGenRenderbuffers();glBindFramebuffer(GL_FRAMEBUFFER,f);glBindTexture(GL_TEXTURE_2D,t);glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,SIZE,SIZE,0,GL_RGBA,GL_UNSIGNED_BYTE,(ByteBuffer)null);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,t,0);glBindRenderbuffer(GL_RENDERBUFFER,d);glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT24,SIZE,SIZE);glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,d);if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)throw new AssertionError("FBO incomplete");return new int[]{f,t};}
    static void quad(int p,float x0,float y0,float x1,float y1,float z){
        int vao=glGenVertexArrays(),vbo=glGenBuffers();glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,vbo);
        glBufferData(GL_ARRAY_BUFFER,new float[]{x0,y0,z,0,0,x1,y0,z,1,0,x1,y1,z,1,1,x0,y0,z,0,0,x1,y1,z,1,1,x0,y1,z,0,1},GL_STATIC_DRAW);
        int pos=glGetAttribLocation(p,"Position"),uv=glGetAttribLocation(p,"UV0"),color=glGetAttribLocation(p,"Color");
        glEnableVertexAttribArray(pos);glVertexAttribPointer(pos,3,GL_FLOAT,false,20,0);
        if(uv>=0){glEnableVertexAttribArray(uv);glVertexAttribPointer(uv,2,GL_FLOAT,false,20,12);}
        if(color>=0)glVertexAttrib4f(color,1,1,1,1);
        glDrawArrays(GL_TRIANGLES,0,6);glDeleteBuffers(vbo);glDeleteVertexArrays(vao);
    }
    static void pixel(int x,int y,int r,int g,int b,String label){ByteBuffer p=BufferUtils.createByteBuffer(4);glReadPixels(x,y,1,1,GL_RGBA,GL_UNSIGNED_BYTE,p);if(Math.abs((p.get(0)&255)-r)>2||Math.abs((p.get(1)&255)-g)>2||Math.abs((p.get(2)&255)-b)>2)throw new AssertionError(label+": "+(p.get(0)&255)+","+(p.get(1)&255)+","+(p.get(2)&255));}
}
