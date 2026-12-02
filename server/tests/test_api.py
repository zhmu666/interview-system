from fastapi.testclient import TestClient
from app.main import app
client = TestClient(app)
def test_health():
    assert client.get('/health').json()['data']['status'] == 'running'
def test_sessions():
    a=client.post('/api/v1/sessions',json={})
    b=client.post('/api/v1/sessions',json={})
    assert a.status_code==201
    assert a.json()['data']['session_id'] != b.json()['data']['session_id']
def test_modules():
    assert [m['id'] for m in client.get('/api/v1/modules').json()['data']] == [f'M{i}' for i in range(1,11)]
def test_validation():
    assert client.post('/api/v1/sessions',json={'title':''}).json()['code']=='VALIDATION_ERROR'
